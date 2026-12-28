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
		// 空白格优先补齐同种物品，再使用第一个有空间的盒子。
		for (boolean empty : List.of(false, true)) {
			for (Bag bag : boxes(selected)) {
				var slots = bag.items();
				for (int i = 0; i < slots.size(); i++) {
					if (slots.get(i).isEmpty() == empty && room(slots.get(i), stack)) {
						int index = i;
						return single(bag, true, box -> ShulkerTransfer.pickup(box, index, one));
					}
				}
			}
		}
		return false;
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

	@Override
	void quickStore(Bag selected, Slot source, ItemStack match) {
		var item = match == null ? source.getItem().copy() : match;
		if (item.isEmpty() || BundleInventory.isBox(item)) {
			return;
		}
		List<Slot> sources = match == null ? List.of(source) : storage;
		ShulkerTransfer.start(boxes(selected), false, bag ->
				sources.stream().anyMatch(slot -> ItemStack.isSameItemSameComponents(slot.getItem(), item))
						&& bag.items().stream().anyMatch(stack -> room(stack, item)), (bag, box) -> {
			for (Slot slot : sources) {
				if (slot.allowModification(client.player) && ItemStack.isSameItemSameComponents(slot.getItem(), item)) {
					box.findSlot(client.player.getInventory(), slot.getContainerSlot()).ifPresent(index -> shift(box, index));
				}
			}
		}, null);
	}

	@Override
	void quickTake(List<Entry> entries) {
		if (entries.isEmpty()) {
			return;
		}
		var boxes = entries.stream().map(Entry::bag).distinct().toList();
		ShulkerTransfer.start(boxes, false,
				bag -> storage.stream().anyMatch(slot -> room(slot.getItem(), entries.getFirst().stack())),
				(bag, box) -> {
					for (var entry : entries) {
						if (entry.bag() == bag) {
							takeIfUnchanged(box, entry);
						}
					}
					// 开盒期间收到的同盒 Shift 连点，一次开盒即可完成。
					if (entries.size() == 1) {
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
