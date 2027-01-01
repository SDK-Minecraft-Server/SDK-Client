package com.sdkarchive.bundle;

import com.sdkarchive.bundle.BundleInventory.Bag;
import com.sdkarchive.bundle.BundleInventory.Entry;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

//#if MC >= 260100
import net.minecraft.world.inventory.ContainerInput;
//#else
//$$ import net.minecraft.world.inventory.ClickType;
//#endif

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

final class ShulkerActions extends StorageActions {
	private final Function<Bag, Entry> nextTake;

	ShulkerActions(Minecraft client, InventoryMenu menu, BundleInventory inventory, Function<Bag, Entry> nextTake) {
		super(client, menu, inventory);
		this.nextTake = nextTake;
	}

	private List<Bag> boxes(Bag selected) {
		return selected == null ? inventory.bags() : List.of(selected);
	}

	private static boolean room(ItemStack stack, ItemStack incoming) {
		return stack.isEmpty() || (ItemStack.isSameItemSameComponents(stack, incoming)
				&& stack.getCount() < stack.getMaxStackSize());
	}

	private static boolean single(Bag bag, boolean cursor, Consumer<ShulkerBoxMenu> operation) {
		return ShulkerTransfer.start(List.of(bag), cursor, box -> true, (box, menu) -> operation.accept(menu), null);
	}

	@Override
	void pickup(Entry entry, boolean half) {
		single(entry.bag(), true, box -> ShulkerTransfer.pickup(box, entry.index(), half));
	}

	@Override
	boolean place(Bag selected, Entry entry, boolean one) {
		var stack = menu.getCarried();
		if (BundleInventory.isBox(stack)) {
			return false;
		}
		if (entry != null) {
			return single(entry.bag(), true, box -> ShulkerTransfer.pickup(box, entry.index(), one));
		}
		var target = findRoom(selected, stack);
		return target != null && single(target.bag(), true, box -> ShulkerTransfer.pickup(box, target.index(), one));
	}

	private record Target(Bag bag, int index) {}

	private Target findRoom(Bag selected, ItemStack stack) {
		// 空白格优先补齐同种物品，再使用第一个有空间的盒子。
		for (boolean empty : List.of(false, true)) {
			for (Bag bag : boxes(selected)) {
				var slots = bag.items();
				for (int i = 0; i < slots.size(); i++) {
					if (slots.get(i).isEmpty() == empty && room(slots.get(i), stack)) {
						return new Target(bag, i);
					}
				}
			}
		}
		return null;
	}

	private static void shift(ShulkerBoxMenu box, int slot) {
		//#if MC >= 260100
		ShulkerTransfer.click(box, slot, 0, ContainerInput.QUICK_MOVE);
		//#else
		//$$ ShulkerTransfer.click(box, slot, 0, ClickType.QUICK_MOVE);
		//#endif
	}

	private static void takeIfUnchanged(ShulkerBoxMenu box, Entry entry) {
		if (ItemStack.matches(box.getSlot(entry.index()).getItem(), entry.stack())) {
			shift(box, entry.index());
		}
	}

	// 在已打开的菜单里分出一件或留下一件，同一批拖动共用这次开盒。
	private void move(ShulkerBoxMenu box, int from, Amount amount, Slot preferred) {
		if (amount != Amount.ONE && amount != Amount.LEAVE_ONE) {
			shift(box, from);
			return;
		}
		var source = box.getSlot(from);
		var stack = source.getItem().copy();
		if (stack.isEmpty() || !source.allowModification(client.player) || !box.getCarried().isEmpty()
				|| (amount == Amount.LEAVE_ONE && stack.getCount() == 1)) {
			return;
		}
		boolean storing = from >= BundleInventory.BOX_SIZE;
		var targets = storing ? box.slots.subList(0, BundleInventory.BOX_SIZE)
				: box.slots.subList(BundleInventory.BOX_SIZE, box.slots.size()).reversed();
		boolean picked = false;
		for (boolean empty : List.of(false, true)) {
			for (var target : targets) {
				if (preferred != null && target.getContainerSlot() != preferred.getContainerSlot()) {
					continue;
				}
				if (target.hasItem() == empty || !target.mayPlace(stack) || !room(target.getItem(), stack)) {
					continue;
				}
				if (!picked) {
					ShulkerTransfer.pickup(box, from, false);
					if (!ItemStack.matches(box.getCarried(), stack)) {
						if (!box.getCarried().isEmpty()) {
							ShulkerTransfer.pickup(box, from, false);
						}
						return;
					}
					picked = true;
					if (amount == Amount.LEAVE_ONE) {
						ShulkerTransfer.pickup(box, from, true);
					}
				}
				ShulkerTransfer.pickup(box, target.index, amount == Amount.ONE && stack.getCount() > 1);
				if (box.getCarried().isEmpty()) {
					return;
				}
				if (amount == Amount.ONE) {
					ShulkerTransfer.pickup(box, from, false);
					return;
				}
			}
		}
		if (picked) {
			ShulkerTransfer.pickup(box, from, false);
		}
	}

	@Override
	void storeOne(Entry target, Slot source) {
		// 分格显示时，反向滚轮只能补当前格，不能补到盒内更靠前的同类堆。
		var stack = source.getItem().copy();
		if (!room(target.stack(), stack)) {
			return;
		}
		single(target.bag(), false, box -> {
			var slot = box.getSlot(target.index());
			if (ItemStack.matches(slot.getItem(), target.stack()) && ItemStack.matches(source.getItem(), stack)) {
				box.findSlot(client.player.getInventory(), source.getContainerSlot())
						.ifPresent(index -> move(box, index, Amount.ONE, slot));
			}
		});
	}

	@Override
	void storeSlots(Bag selected, List<Slot> sources, Amount amount) {
		var items = sources.stream().filter(this::canStore).filter(slot -> amount != Amount.LEAVE_ONE || slot.getItem().getCount() > 1)
				.collect(Collectors.toMap(Function.identity(), slot -> slot.getItem().copy()));
		if (items.isEmpty()) {
			return;
		}
		ShulkerTransfer.start(boxes(selected), false, bag -> {
			var contents = bag.items();
			return items.entrySet().stream().anyMatch(e -> ItemStack.matches(e.getKey().getItem(), e.getValue())
					&& contents.stream().anyMatch(stack -> room(stack, e.getValue())));
		}, (bag, box) -> {
			for (Slot slot : sources) {
				if (canStore(slot) && items.containsKey(slot) && ItemStack.matches(slot.getItem(), items.get(slot))) {
					box.findSlot(client.player.getInventory(), slot.getContainerSlot()).ifPresent(index -> move(box, index, amount, null));
					// 跨盒续存时只能继续移动本次操作剩余的物品，单件模式每个来源最多一件。
					if (!slot.hasItem() || (amount == Amount.ONE && slot.getItem().getCount() < items.get(slot).getCount())
							|| (amount == Amount.LEAVE_ONE && slot.getItem().getCount() <= 1)) {
						items.remove(slot);
					} else {
						items.put(slot, slot.getItem().copy());
					}
				}
			}
		}, null);
	}

	@Override
	void quickTake(List<Entry> entries, Amount amount, Slot preferred) {
		if (entries.isEmpty()) {
			return;
		}
		var boxes = entries.stream().map(Entry::bag).distinct().toList();
		ShulkerTransfer.start(boxes, false,
				bag -> entries.stream().anyMatch(entry -> entry.bag() == bag && destination(entry.stack(), preferred) != null
						&& (amount != Amount.LEAVE_ONE || entry.stack().getCount() > 1)),
				(bag, box) -> {
					for (var entry : entries) {
						if (entry.bag() == bag && ItemStack.matches(box.getSlot(entry.index()).getItem(), entry.stack())) {
							move(box, entry.index(), amount, preferred);
						}
					}
					// 开盒期间收到的同盒 Shift 连点，一次开盒即可完成。
					if (amount == Amount.STACK && entries.size() == 1) {
						Entry next;
						while ((next = nextTake.apply(bag)) != null) {
							takeIfUnchanged(box, next);
						}
					}
				}, null);
	}

	@Override
	void swap(Bag selected, Entry entry, int inventorySlot) {
		var stack = client.player.getInventory().getItem(inventorySlot);
		if (BundleInventory.isBox(stack)) {
			return;
		}
		if (entry != null) {
			single(entry.bag(), false, box -> ShulkerTransfer.swap(box, entry.index(), inventorySlot));
		} else if (!stack.isEmpty()) {
			for (var bag : boxes(selected)) {
				int empty = bag.items().indexOf(ItemStack.EMPTY);
				if (empty >= 0) {
					single(bag, false, box -> ShulkerTransfer.swap(box, empty, inventorySlot));
					return;
				}
			}
		}
	}

	@Override
	void drop(Entry entry, boolean whole) {
		if (entry != null) {
			//#if MC >= 260100
			single(entry.bag(), false, box -> ShulkerTransfer.click(box, entry.index(), whole ? 1 : 0, ContainerInput.THROW));
			//#else
			//$$ single(entry.bag(), false, box -> ShulkerTransfer.click(box, entry.index(), whole ? 1 : 0, ClickType.THROW));
			//#endif
		}
	}

	@Override
	void dropAll(Bag selected, ItemStack stack) {
		if (stack.isEmpty()) {
			return;
		}
		ShulkerTransfer.start(boxes(selected), false,
				bag -> bag.items().stream().anyMatch(item -> ItemStack.isSameItemSameComponents(item, stack)),
				(bag, box) -> {
					for (int i = 0; i < BundleInventory.BOX_SIZE; i++) {
						if (ItemStack.isSameItemSameComponents(box.getSlot(i).getItem(), stack)) {
							//#if MC >= 260100
							ShulkerTransfer.click(box, i, 1, ContainerInput.THROW);
							//#else
							//$$ ShulkerTransfer.click(box, i, 1, ClickType.THROW);
							//#endif
						}
					}
				}, null);
	}

	@Override
	void collect(List<Entry> matches) {
		ItemStack carried = menu.getCarried().copy();
		if (!carried.isStackable() || carried.getCount() >= carried.getMaxStackSize()) {
			return;
		}
		if (matches.isEmpty()) {
			collectFrom(menu);
			return;
		}
		var boxes = matches.stream().map(Entry::bag).distinct().toList();
		ShulkerTransfer.start(boxes, true, bag -> ItemStack.isSameItemSameComponents(carried, menu.getCarried())
				&& menu.getCarried().getCount() < menu.getCarried().getMaxStackSize(), (bag, box) -> collectFrom(box), null);
	}

	private void collectFrom(AbstractContainerMenu container) {
		int empty = client.player.getInventory().getFreeSlot();
		if (empty >= 0) {
			int slot = container.findSlot(client.player.getInventory(), empty).orElseThrow();
			//#if MC >= 260100
			ShulkerTransfer.click(container, slot, 0, ContainerInput.PICKUP_ALL);
			//#else
			//$$ ShulkerTransfer.click(container, slot, 0, ClickType.PICKUP_ALL);
			//#endif
		}
	}

	// 满背包直接与主手交换，空格也可以在主背包中。
	static boolean supply(Entry entry, int target, BooleanSupplier valid, Runnable retry) {
		var player = Minecraft.getInstance().player;
		var original = player.getInventory().getItem(target).copy();
		if (BundleInventory.isBox(original)) {
			return false;
		}
		return ShulkerTransfer.start(List.of(entry.bag()), false,
				bag -> valid.getAsBoolean() && ItemStack.matches(original, player.getInventory().getItem(target)), (bag, box) -> {
					if (target < Inventory.getSelectionSize()) {
						ShulkerTransfer.swap(box, entry.index(), target);
					} else {
						int slot = box.findSlot(player.getInventory(), target).orElseThrow();
						ShulkerTransfer.pickup(box, entry.index(), false);
						ShulkerTransfer.pickup(box, slot, false);
					}
				}, () -> {
					if (valid.getAsBoolean() && ItemStack.matches(player.getInventory().getItem(target), entry.stack())) {
						retry.run();
					}
				});
	}
}
