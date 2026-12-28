package com.sdkarchive.bundle;

import com.sdkarchive.bundle.BundleInventory.Entry;
import com.sdkarchive.config.ClientConfig;
import fi.dy.masa.malilib.util.GuiUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;

public final class BundleEasyPlace {
	private BundleEasyPlace() {
	}

	private static int selectedSlot(Inventory inventory) {
		//#if MC >= 12105
		return inventory.getSelectedSlot();
		//#else
		//$$ return inventory.selected;
		//#endif
	}

	public static boolean supply(ItemStack required, Runnable retry) {
		if (!ClientConfig.EASY_PLACE.getBooleanValue() || required.isEmpty() || GuiUtils.getCurrentScreen() != null) {
			return false;
		}
		if (ShulkerTransfer.busy()) {
			return true;
		}
		var client = Minecraft.getInstance();
		var player = client.player;
		if (player == null || client.gameMode == null || player.isSpectator() || player.hasInfiniteMaterials()
				|| player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()) {
			return false;
		}

		// 背包或手中已有材料时，沿用投影模组的选取逻辑。
		var inventory = player.getInventory();
		ItemStack hand = player.getMainHandItem();
		if (inventory.findSlotMatchingItem(required) >= 0 || ItemStack.isSameItem(hand, required)
				|| (hand.isEmpty() && ItemStack.isSameItem(player.getOffhandItem(), required))) {
			return false;
		}

		int target = inventory.getFreeSlot();
		int selected = selectedSlot(inventory);
		boolean full = target < 0;
		if (full) {
			target = selected;
		}

		// 收纳袋是同步操作，先尝试它，再向服务端申请打开潜影盒。
		if (fromBundle(client, required, target, full, hand) || !ShulkerTransfer.available()) {
			return false;
		}
		var boxes = new BundleInventory(client, player.inventoryMenu, true);
		boxes.refresh();
		for (var entry : boxes.search(null, "")) {
			if (ItemStack.isSameItemSameComponents(entry.stack(), required)) {
				var position = player.position();
				float yaw = player.getYRot();
				float pitch = player.getXRot();
				// 开盒期间切换快捷栏、移动或转身时，不再自动放置。
				return ShulkerActions.supply(entry, target, () -> ClientConfig.EASY_PLACE.getBooleanValue()
						&& GuiUtils.getCurrentScreen() == null && selectedSlot(inventory) == selected
						&& player.position().distanceToSqr(position) < 0.01
						&& yaw == player.getYRot() && pitch == player.getXRot(), retry);
			}
		}
		return false;
	}

	private static boolean fromBundle(Minecraft client, ItemStack required, int target, boolean full, ItemStack hand) {
		if (full && hand.getItem() instanceof BundleItem) {
			return false;
		}
		var bundles = new BundleInventory(client, client.player.inventoryMenu, false);
		bundles.refresh();
		for (var bag : bundles.bags()) {
			var items = bag.items();
			for (int i = 0; i < items.size(); i++) {
				var stack = items.get(i);
				if (!ItemStack.isSameItemSameComponents(stack, required)) {
					continue;
				}
				var entry = new Entry(bag, i, stack);
				// 满背包时跳过放不下原主手的袋子，继续找下一只。
				if (!entry.canTake() || (full && bag.capacity(hand, entry) < hand.getCount())) {
					continue;
				}
				new BundleActions(client, client.player.inventoryMenu, bundles).swap(bag, entry, target);
				return true;
			}
		}
		return false;
	}
}
