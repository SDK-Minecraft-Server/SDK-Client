package com.sdkarchive.bundle;

import com.sdkarchive.bundle.BundleInventory.Bag;
import com.sdkarchive.bundle.BundleInventory.Entry;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.List;

// 两种终端共用输入逻辑，具体存取交给各自的容器。
abstract class StorageActions {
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

	abstract void pickup(Entry entry, boolean half);
	abstract boolean place(Bag selected, Entry entry, boolean single);
	abstract void quickStore(Bag selected, Slot source, ItemStack match);
	abstract void quickTake(List<Entry> entries);
	abstract void swap(Bag selected, Entry entry, int inventorySlot);
	abstract void drop(Entry entry, boolean whole);
	abstract void collect(List<Entry> matches);
}
