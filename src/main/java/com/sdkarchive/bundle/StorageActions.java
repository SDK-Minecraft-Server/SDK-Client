package com.sdkarchive.bundle;

import com.sdkarchive.bundle.BundleInventory.Bag;
import com.sdkarchive.bundle.BundleInventory.Entry;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;

import java.util.List;

// 两种终端共用输入逻辑，具体存取交给各自的容器。
abstract class StorageActions {
	enum Amount { ONE, LEAVE_ONE, STACK, MATCHING, ALL }

	final Minecraft client;
	final InventoryMenu menu;
	final BundleInventory inventory;
	final List<Slot> storage;

	StorageActions(Minecraft client, InventoryMenu menu, BundleInventory inventory) {
		this.client = client;
		this.menu = menu;
		this.inventory = inventory;
		storage = menu.slots.stream().filter(slot -> slot.container == client.player.getInventory()
				&& slot.getContainerSlot() < Inventory.INVENTORY_SIZE).toList();
	}

	Slot slotAt(double x, double y) {
		for (Slot slot : storage) {
			if (slot.isActive() && x >= slot.x - 1 && x < slot.x + 17 && y >= slot.y - 1 && y < slot.y + 17) {
				return slot;
			}
		}
		return null;
	}

	boolean canStore(Slot slot) {
		return slot != null && slot.hasItem() && slot.isActive() && slot.allowModification(client.player)
				&& !(inventory.shulkers ? BundleInventory.isBox(slot.getItem()) : slot.getItem().getItem() instanceof BundleItem);
	}

	Slot matchingSource(ItemStack stack) {
		return storage.stream().filter(this::canStore)
				.filter(slot -> ItemStack.isSameItemSameComponents(stack, slot.getItem())).findFirst().orElse(null);
	}

	// 反向滚动只补鼠标指向的格子，正向滚动先合并再找空位。
	Slot destination(ItemStack stack, Slot preferred) {
		Slot empty = null;
		for (Slot slot : preferred == null ? storage.reversed() : List.of(preferred)) {
			if (!slot.isActive() || !slot.mayPlace(stack)) {
				continue;
			}
			if (ItemStack.isSameItemSameComponents(slot.getItem(), stack)
					&& slot.getItem().getCount() < slot.getMaxStackSize(stack)) {
				return slot;
			}
			if (empty == null && !slot.hasItem()) {
				empty = slot;
			}
		}
		return empty;
	}

	List<Slot> matchingSlots(ItemStack match) {
		return storage.stream().filter(this::canStore)
				.filter(slot -> match == null || ItemStack.isSameItemSameComponents(slot.getItem(), match)).toList();
	}

	void storeOne(Entry target, Slot source) {
		storeSlots(target.bag(), List.of(source), Amount.ONE);
	}

	abstract void pickup(Entry entry, boolean half);
	abstract boolean place(Bag selected, Entry entry, boolean single);
	abstract void storeSlots(Bag selected, List<Slot> sources, Amount amount);
	abstract void quickTake(List<Entry> entries, Amount amount, Slot preferred);
	abstract void swap(Bag selected, Entry entry, int inventorySlot);
	abstract void drop(Entry entry, boolean whole);

	abstract void dropAll(Bag selected, ItemStack stack);
	abstract void collect(List<Entry> matches);
}
