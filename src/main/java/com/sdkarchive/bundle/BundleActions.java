package com.sdkarchive.bundle;

import com.sdkarchive.bundle.BundleInventory.Bag;
import com.sdkarchive.bundle.BundleInventory.Entry;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;

//#if MC >= 12102
import net.minecraft.network.protocol.game.ServerboundSelectBundleItemPacket;
//#endif
//#if MC >= 260100
import net.minecraft.world.inventory.ContainerInput;
//#else
//$$ import net.minecraft.world.inventory.ClickType;
//#endif

import java.util.List;
import java.util.function.Consumer;

// 面板格子没有服务端槽号，所有操作都通过真实槽位完成。
final class BundleActions extends StorageActions {
	//#if MC >= 12102
	private static final int INSERT_BUTTON = 0;
	//#else
	//$$ private static final int INSERT_BUTTON = 1;
	//#endif

	BundleActions(Minecraft client, InventoryMenu menu, BundleInventory inventory) {
		super(client, menu, inventory);
	}

	private Slot spare(ItemStack stack) {
		// 只借用空的背包格，不动装备和合成栏。
		for (Slot slot : storage) {
			if (!slot.hasItem() && slot.isActive() && slot.mayPickup(client.player)
					&& slot.mayPlace(stack) && slot.getMaxStackSize(stack) >= stack.getCount()) {
				return slot;
			}
		}
		return null;
	}

	private boolean take(Entry entry) {
		if (entry == null || !entry.canTake() || !menu.getCarried().isEmpty()) {
			return false;
		}
		Bag bag = entry.bag();
		Slot slot = bag.slot();
		if (!bag.contents().equals(slot.getItem().get(DataComponents.BUNDLE_CONTENTS)) || !slot.allowModification(client.player)) {
			return false;
		}
		//#if MC >= 12102
		if (entry.index() != bag.selectedIndex()) {
			var connection = client.getConnection();
			if (connection == null) {
				return false;
			}
			menu.setSelectedBundleItemIndex(slot.index, entry.index());
			connection.send(new ServerboundSelectBundleItemPacket(slot.index, entry.index()));
		}
		//#endif
		click(slot, 1);
		// 下一步换位或丢弃前，核实实际拿到的物品。
		return ItemStack.matches(menu.getCarried(), entry.stack());
	}

	private boolean insert(Bag bag) {
		var stack = menu.getCarried();
		if (bag.capacity(stack, null) == 0 || !bag.slot().allowModification(client.player)) {
			return false;
		}
		int count = stack.getCount();
		click(bag.slot(), INSERT_BUTTON);
		return menu.getCarried().getCount() < count;
	}

	void pickup(Entry entry, boolean half) {
		if (!half || entry.stack().getCount() == 1) {
			take(entry);
			return;
		}
		Slot temp = spare(entry.stack());
		if (temp == null || !take(entry)) {
			return;
		}
		// 原版右键向上取整，奇数时多留一个给鼠标。
		click(temp, 0);
		click(temp, 1);
		if (entry.stack().getCount() % 2 != 0) {
			click(temp, 1);
		}
		insert(entry.bag());
		if (menu.getCarried().isEmpty()) {
			click(temp, 0);
		}
	}

	boolean place(Bag selected, Entry entry, boolean single) {
		ItemStack stack = menu.getCarried();
		if (entry != null && !ItemStack.isSameItemSameComponents(entry.stack(), stack)) {
			return exchangeCursor(entry, stack);
		}
		// 点击已有物品时只向原袋合并，空格按当前筛选选择袋子。
		Bag target = entry == null ? selected : entry.bag();
		for (Bag bag : inventory.bags()) {
			if (target != null && target != bag) {
				continue;
			}
			int amount = bag.capacity(stack, null);
			if (amount > 0) {
				return single && amount > 1 ? placeOne(bag, stack) : insert(bag);
			}
		}
		return false;
	}

	private boolean placeOne(Bag bag, ItemStack stack) {
		// 只需一个空格。先放一件，再拿袋子收走它，最后换回余量。
		Slot one = spare(stack);
		Slot slot = bag.slot();
		if (one == null || !slot.mayPlace(stack) || slot.getMaxStackSize(stack) < stack.getCount() - 1) {
			return false;
		}
		click(one, 1);
		click(slot, 1 - INSERT_BUTTON);
		if (menu.getCarried().getItem() instanceof BundleItem) {
			click(one, INSERT_BUTTON);
			click(slot, 1 - INSERT_BUTTON);
		}
		if (one.hasItem()) {
			click(one, 0);
			return false;
		}
		return true;
	}

	private boolean exchangeCursor(Entry entry, ItemStack stack) {
		Slot temp = spare(stack);
		if (temp == null || !entry.canTake() || entry.stack().getItem() instanceof BundleItem
				|| !temp.mayPlace(entry.stack()) || entry.bag().capacity(stack, entry) < stack.getCount()) {
			return false;
		}
		click(temp, 0);
		if (take(entry)) {
			click(temp, 0);
			insert(entry.bag());
		}
		if (!menu.getCarried().isEmpty()) {
			return false;
		}
		click(temp, 0);
		return ItemStack.matches(menu.getCarried(), entry.stack());
	}

	// 按住物品 Shift 转移时，预留原物品的中转格。
	private void withFreeCursor(Consumer<Slot> transfer) {
		if (menu.getCarried().isEmpty()) {
			transfer.accept(null);
			return;
		}
		Slot temp = spare(menu.getCarried());
		if (temp == null) {
			return;
		}
		click(temp, 0);
		if (menu.getCarried().isEmpty()) {
			transfer.accept(temp);
			if (menu.getCarried().isEmpty()) {
				click(temp, 0);
			}
		}
	}

	@Override
	void storeSlots(Bag selected, List<Slot> sources, Amount amount) {
		withFreeCursor(reserved -> {
			for (var slot : sources) {
				if (slot != reserved && canStore(slot)) {
					storeFrom(selected, slot, amount);
				}
			}
		});
	}

	private void storeFrom(Bag selected, Slot source, Amount amount) {
		if (!menu.getCarried().isEmpty() || !source.hasItem() || !source.isActive() || !source.allowModification(client.player)) {
			return;
		}
		if (amount == Amount.LEAVE_ONE && source.getItem().getCount() <= 1) {
			return;
		}
		// 全部模式连续填袋，装不下的部分放回原格。
		for (Bag bag : inventory.bags()) {
			if (selected != null && selected.slot() != bag.slot()) {
				continue;
			}
			if (menu.getCarried().isEmpty()) {
				if (bag.capacity(source.getItem(), null) == 0) {
					continue;
				}
				click(source, 0);
				if (amount == Amount.ONE) {
					place(bag, null, true);
					break;
				}
				if (amount == Amount.LEAVE_ONE) {
					click(source, 1);
				}
			}
			insert(bag);
			if (menu.getCarried().isEmpty()) {
				return;
			}
		}
		if (!menu.getCarried().isEmpty()) {
			click(source, 0);
		}
	}

	@Override
	void quickTake(List<Entry> entries, Amount amount, Slot preferred) {
		if (entries.isEmpty()) {
			return;
		}
		withFreeCursor(reserved -> {
			for (Entry entry : entries) {
				var bag = entry.bag();
				var contents = bag.slot().getItem().get(DataComponents.BUNDLE_CONTENTS);
				if (entries.size() > 1 && contents != null && !contents.equals(bag.contents())) {
					// 同袋的前一组已经取走，按物品和组件重新定位。
					var current = new Bag(bag.number(), bag.slot(), contents, null);
					var items = current.items();
					for (int i = 0; i < items.size(); i++) {
						if (ItemStack.matches(items.get(i), entry.stack())) {
							moveToInventory(new Entry(current, i, items.get(i)), reserved, amount, preferred);
							break;
						}
					}
				} else {
					moveToInventory(entry, reserved, amount, preferred);
				}
			}
		});
	}

	private void moveToInventory(Entry entry, Slot reserved, Amount amount, Slot preferred) {
		// 和箱子一样，从快捷栏末端开始，先合并再找空位。
		var stack = entry.stack();
		if (amount == Amount.LEAVE_ONE && stack.getCount() <= 1) {
			return;
		}
		boolean picked = false;
		for (int pass = 0; pass < 2; pass++) {
			for (Slot slot : preferred == null ? storage.reversed() : List.of(preferred)) {
				if (slot == reserved || !slot.isActive() || !slot.mayPlace(stack) || slot.hasItem() != (pass == 0)) {
					continue;
				}
				if (slot.hasItem() && (!ItemStack.isSameItemSameComponents(slot.getItem(), stack)
						|| slot.getItem().getCount() >= slot.getMaxStackSize(stack))) {
					continue;
				}
				if (amount == Amount.LEAVE_ONE && !slot.allowModification(client.player)) {
					continue;
				}
				if (!picked && !take(entry)) {
					return;
				}
				picked = true;
				click(slot, amount == Amount.ONE && stack.getCount() > 1 ? 1 : 0);
				if (menu.getCarried().isEmpty()) {
					// 整组放得下时从最后一格存回一件。满背包也可借用该格本身分堆。
					if (amount == Amount.LEAVE_ONE) {
						storeFrom(entry.bag(), slot, Amount.ONE);
					}
					return;
				}
				if (amount == Amount.ONE) {
					insert(entry.bag());
					return;
				}
			}
		}
		if (picked) {
			insert(entry.bag());
		}
	}

	void swap(Bag selected, Entry entry, int inventorySlot) {
		for (Slot target : menu.slots) {
			if (target.container != client.player.getInventory() || target.getContainerSlot() != inventorySlot || !target.isActive()) {
				continue;
			}
			if (entry == null) {
				storeFrom(selected, target, Amount.STACK);
			} else if (target.mayPlace(entry.stack()) && target.getMaxStackSize(entry.stack()) >= entry.stack().getCount()) {
				swapWith(entry, target);
			}
			return;
		}
	}

	private void swapWith(Entry entry, Slot target) {
		if (!target.hasItem()) {
			if (take(entry)) {
				click(target, 0);
			}
			return;
		}
		// 先在副本里验证腾出空间后能放回整组。
		var other = target.getItem();
		if (!entry.canTake() || !target.allowModification(client.player) || entry.stack().getItem() instanceof BundleItem
				|| entry.bag().capacity(other, entry) < other.getCount()) {
			return;
		}
		if (ItemStack.isSameItemSameComponents(entry.stack(), other)) {
			// 同类物品直接点击会合并，借空格中转。
			Slot temp = spare(entry.stack());
			if (temp == null || !take(entry)) {
				return;
			}
			click(temp, 0);
			click(target, 0);
			insert(entry.bag());
			if (menu.getCarried().isEmpty()) {
				click(temp, 0);
				click(target, 0);
			}
		} else if (take(entry)) {
			click(target, 0);
			insert(entry.bag());
		}
	}

	void drop(Entry entry, boolean whole) {
		if (take(entry)) {
			// 只丢鼠标上已核对的物品，绝不向收纳袋槽发送 THROW。
			pickup(AbstractContainerMenu.SLOT_CLICKED_OUTSIDE, whole ? 0 : 1);
			if (!menu.getCarried().isEmpty()) {
				insert(entry.bag());
			}
		}
	}

	@Override
	void dropAll(Bag selected, ItemStack stack) {
		for (Bag bag : selected == null ? inventory.bags() : List.of(selected)) {
			while (true) {
				var contents = bag.slot().getItem().get(DataComponents.BUNDLE_CONTENTS);
				if (contents == null) {
					break;
				}
				var current = new Bag(bag.number(), bag.slot(), contents, bag.box());
				var items = current.items();
				int index = -1;
				for (int i = 0; i < items.size(); i++) {
					if (!items.get(i).isEmpty() && ItemStack.isSameItemSameComponents(items.get(i), stack)) {
						index = i;
						break;
					}
				}
				if (index < 0) {
					break;
				}
				drop(new Entry(current, index, items.get(index)), true);
				if (contents.equals(bag.slot().getItem().get(DataComponents.BUNDLE_CONTENTS))) {
					break;
				}
			}
		}
	}

	void collect(List<Entry> matches) {
		ItemStack stack = menu.getCarried();
		if (!stack.isStackable() || stack.getCount() >= stack.getMaxStackSize()) {
			return;
		}
		Slot temp = spare(stack);
		if (temp == null) {
			return;
		}
		// 先汇总面板里的同类物品，再让原版从玩家背包补齐。
		int limit = temp.getMaxStackSize(stack);
		click(temp, 0);
		for (Entry entry : matches) {
			if (temp.getItem().getCount() >= limit) {
				break;
			}
			if (take(entry)) {
				click(temp, 0);
				if (!menu.getCarried().isEmpty()) {
					insert(entry.bag());
				}
			}
		}
		if (menu.getCarried().isEmpty()) {
			click(temp, 0);
			//#if MC >= 260100
			client.gameMode.handleContainerInput(menu.containerId, temp.index, 0, ContainerInput.PICKUP_ALL, client.player);
			//#else
			//$$ client.gameMode.handleInventoryMouseClick(menu.containerId, temp.index, 0, ClickType.PICKUP_ALL, client.player);
			//#endif
		}
	}

	private void click(Slot slot, int button) {
		pickup(slot.index, button);
	}

	private void pickup(int index, int button) {
		//#if MC >= 260100
		client.gameMode.handleContainerInput(menu.containerId, index, button, ContainerInput.PICKUP, client.player);
		//#else
		//$$ client.gameMode.handleInventoryMouseClick(menu.containerId, index, button, ClickType.PICKUP, client.player);
		//#endif
	}
}
