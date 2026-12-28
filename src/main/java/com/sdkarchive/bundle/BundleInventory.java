package com.sdkarchive.bundle;

import com.sdkarchive.config.ClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ShulkerBoxBlock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

final class BundleInventory {
	static final int BOX_SIZE = 27;

	record Bag(int number, Slot slot, BundleContents contents, ItemContainerContents box) {
		// 连续转移时，每次都按槽位的最新内容试放。
		int capacity(ItemStack stack, Entry replaced) {
			var current = slot.getItem().get(DataComponents.BUNDLE_CONTENTS);
			if (current == null || stack.isEmpty() || stack.getItem() instanceof BundleItem) {
				return 0;
			}
			//#if MC >= 260300
			var copy = current.asMutable();
			//#else
			//$$ var copy = new BundleContents.Mutable(current);
			//#endif
			if (replaced != null) {
				//#if MC >= 12102
				if (replaced.index() != selectedIndex()) {
					copy.toggleSelectedItem(replaced.index());
				}
				//#endif
				var removed = copy.removeOne();
				if (removed == null || !ItemStack.matches(removed, replaced.stack())) {
					return 0;
				}
			}
			return copy.tryInsert(stack.copy());
		}

		//#if MC >= 12102
		int selectedIndex() {
			// 未选中时默认取第一组，重复选择会取消选中。
			//#if MC >= 260100
			return Math.max(0, BundleItem.getSelectedItemIndex(slot.getItem()));
			//#else
			//$$ return Math.max(0, BundleItem.getSelectedItem(slot.getItem()));
			//#endif
		}
		//#endif

		List<ItemStack> items() {
			if (box != null) {
				// 保留空槽位，筛选后仍能定位到盒内原格。
				var slots = NonNullList.withSize(BOX_SIZE, ItemStack.EMPTY);
				box.copyInto(slots);
				return slots;
			}
			//#if MC >= 260300
			return contents.itemCopies().toList();
			//#else
			//$$ return contents.itemCopyStream().toList();
			//#endif
		}
	}

	// 搜索结果保留来源和袋内原始索引。
	record Entry(Bag bag, int index, ItemStack stack) {
		boolean canTake() {
			// 1.21.2 之前只能取出袋口第一组。
			//#if MC >= 12102
			return true;
			//#else
			//$$ return bag.box() != null || index == 0;
			//#endif
		}
	}

	private final Minecraft client;
	private final InventoryMenu menu;
	final boolean shulkers;
	private final Set<String> whitelist;
	private final Set<String> blacklist;
	private List<Bag> bags = List.of();

	BundleInventory(Minecraft client, InventoryMenu menu, boolean shulkers) {
		this.client = client;
		this.menu = menu;
		this.shulkers = shulkers;
		whitelist = names((shulkers ? ClientConfig.SHULKER_WHITELIST : ClientConfig.BUNDLE_WHITELIST).getStrings());
		blacklist = names((shulkers ? ClientConfig.SHULKER_BLACKLIST : ClientConfig.BUNDLE_BLACKLIST).getStrings());
	}

	static boolean isBox(ItemStack stack) {
		return stack.getItem() instanceof BlockItem item && item.getBlock() instanceof ShulkerBoxBlock;
	}

	static int selectedSlot(Inventory inventory) {
		//#if MC >= 12105
		return inventory.getSelectedSlot();
		//#else
		//$$ return inventory.selected;
		//#endif
	}

	private static Set<String> names(List<String> entries) {
		return entries.stream().filter(name -> !name.isBlank()).collect(Collectors.toUnmodifiableSet());
	}

	private boolean allowed(ItemStack stack) {
		if (whitelist.isEmpty() && blacklist.isEmpty()) {
			return true;
		}
		// 只匹配自定义名称，黑名单优先。
		var customName = stack.get(DataComponents.CUSTOM_NAME);
		if (customName == null) {
			return whitelist.isEmpty();
		}
		String name = customName.getString();
		return !blacklist.contains(name) && (whitelist.isEmpty() || whitelist.contains(name));
	}

	List<Bag> bags() {
		return bags;
	}

	boolean refresh() {
		List<Bag> current = new ArrayList<>();
		var player = client.player;
		if (player != null && client.gameMode != null && player.containerMenu == menu && player.inventoryMenu == menu
				&& !player.isSpectator() && (!shulkers || ShulkerTransfer.available())) {
			// 只扫描主背包、快捷栏和副手。
			for (Slot slot : menu.slots) {
				if (slot.container != player.getInventory() || !slot.isActive() ||
						(slot.getContainerSlot() >= Inventory.INVENTORY_SIZE && slot.getContainerSlot() != Inventory.SLOT_OFFHAND)) {
					continue;
				}
				ItemStack stack = slot.getItem();
				if (stack.getCount() != 1 || !(shulkers ? ShulkerTransfer.canOpen(stack) : stack.getItem() instanceof BundleItem)
						|| !slot.allowModification(player) || !allowed(stack)) {
					continue;
				}
				var contents = shulkers ? null : stack.get(DataComponents.BUNDLE_CONTENTS);
				var box = shulkers ? stack.get(DataComponents.CONTAINER) : null;
				if (contents != null || box != null) {
					current.add(new Bag(current.size() + 1, slot, contents, box));
				}
			}
		}
		if (bags.equals(current)) {
			return false;
		}
		bags = current;
		return true;
	}

	List<Entry> search(Bag selected, String query) {
		String term = query.strip().toLowerCase(Locale.ROOT);
		List<Entry> matches = new ArrayList<>();
		for (Bag bag : bags) {
			if (selected != null && selected != bag) {
				continue;
			}
			List<ItemStack> stacks = bag.items();
			for (int i = 0; i < stacks.size(); i++) {
				ItemStack stack = stacks.get(i);
				if (stack.isEmpty()) {
					continue;
				}
				if (term.isEmpty() || stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains(term)
						|| BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().contains(term)) {
					matches.add(new Entry(bag, i, stack));
				}
			}
		}
		return matches;
	}
}
