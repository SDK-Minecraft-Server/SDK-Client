package com.sdkarchive.bundle;

import com.sdkarchive.bundle.BundleInventory.Bag;
import fi.dy.masa.malilib.util.GuiUtils;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.kyrptonaught.quickshulker.api.Util;
import net.kyrptonaught.quickshulker.client.ClientUtil;
import net.kyrptonaught.quickshulker.network.OpenShulkerPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

//#if MC >= 260100
import net.minecraft.world.inventory.ContainerInput;
//#else
//$$ import net.minecraft.world.inventory.ClickType;
//#endif

import java.util.ArrayDeque;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

// 每次只打开一个盒子，收到服务端内容后再操作原版菜单。
public final class ShulkerTransfer {
	private static final boolean INSTALLED = FabricLoader.getInstance().isModLoaded("quickshulker");
	private static ShulkerTransfer active;

	private final Minecraft client = Minecraft.getInstance();
	private final LocalPlayer player = client.player;
	private final Screen screen = GuiUtils.getCurrentScreen();
	private final ArrayDeque<Bag> queue;
	private final Predicate<Bag> needed;
	private final BiConsumer<Bag, ShulkerBoxMenu> action;
	private final Runnable onSuccess;
	private final boolean useCursor;
	private Bag bag;
	private ItemStack original;
	private BoxMenu menu;
	private Slot buffer;
	private ItemStack buffered;
	private Slot parked;
	private ItemStack parkedStack;
	private ItemContainerContents expected;
	private int ticks;

	private ShulkerTransfer(List<Bag> boxes, boolean useCursor, Predicate<Bag> needed,
			BiConsumer<Bag, ShulkerBoxMenu> action, Runnable onSuccess) {
		this.queue = new ArrayDeque<>(boxes);
		this.useCursor = useCursor;
		this.needed = needed;
		this.action = action;
		this.onSuccess = onSuccess;
	}

	static boolean available() {
		return INSTALLED && Minecraft.getInstance().getConnection() != null
				&& ClientPlayNetworking.canSend(OpenShulkerPacket.OPEN_SHULKER_PACKET_ID);
	}

	static boolean canOpen(ItemStack stack) {
		return INSTALLED && BundleInventory.isBox(stack) && Util.isOpenableItem(stack);
	}

	static boolean busy() {
		return active != null;
	}

	static boolean waiting(Screen screen) {
		return active != null && active.screen == screen;
	}

	static boolean slow() {
		return active != null && active.ticks >= 5;
	}

	static boolean isBuffer(Slot slot) {
		return active != null && active.buffer == slot && active.parked == null;
	}

	static boolean start(List<Bag> boxes, boolean useCursor, Predicate<Bag> needed,
			BiConsumer<Bag, ShulkerBoxMenu> action, Runnable onSuccess) {
		if (busy() || boxes.isEmpty() || !available()) {
			return false;
		}
		var client = Minecraft.getInstance();
		var current = GuiUtils.getCurrentScreen();
		if (current instanceof InventoryScreen) {
			BundlePanel.closeRecipeBook(client);
		} else if (current instanceof CraftingScreen && client.player != null) {
			// 快捷潜影盒会替换当前容器菜单，工作台界面先关闭以保持菜单同步。
			client.player.closeContainer();
		}
		active = new ShulkerTransfer(boxes, useCursor, needed, action, onSuccess);
		return active.next();
	}

	private boolean next() {
		while (!queue.isEmpty()) {
			bag = queue.removeFirst();
			if (!needed.test(bag)) {
				continue;
			}
			original = bag.slot().getItem().copy();
			if (player.containerMenu != player.inventoryMenu || !bag.box().equals(original.get(DataComponents.CONTAINER))
					|| !canOpen(original) || !bag.slot().allowModification(player) || !prepareCursor()) {
				return finish(false);
			}
			ticks = 0;
			expected = null;
			int slot = player.inventoryMenu.findSlot(player.getInventory(), bag.slot().getContainerSlot()).orElse(bag.slot().index);
			if (!ClientUtil.CheckAndSend(original, slot)) {
				return finish(false);
			}
			return true;
		}
		return finish(true);
	}

	// 只接管本次请求对应的原版潜影盒，其余容器正常显示。
	public static boolean open(ClientboundOpenScreenPacket packet) {
		var request = active;
		if (request == null || request.menu != null || request.expected != null || packet.getType() != MenuType.SHULKER_BOX
				|| request.player.containerMenu != request.player.inventoryMenu
				|| request.client.player != request.player || GuiUtils.getCurrentScreen() != request.screen) {
			return false;
		}
		Component title = request.original.getOrDefault(DataComponents.CUSTOM_NAME, Component.translatable("container.shulkerBox"));
		if (!title.getString().equals(packet.getTitle().getString())) {
			return false;
		}
		request.menu = new BoxMenu(packet.getContainerId(), request.player.getInventory());
		request.player.containerMenu = request.menu;
		return true;
	}

	private static final class BoxMenu extends ShulkerBoxMenu {
		boolean ready;

		BoxMenu(int id, Inventory inventory) {
			super(id, inventory);
		}

		@Override
		public void initializeContents(int state, List<ItemStack> stacks, ItemStack carried) {
			super.initializeContents(state, stacks, carried);
			ready = true;
		}

		ItemContainerContents contents() {
			return ItemContainerContents.fromItems(slots.subList(0, BundleInventory.BOX_SIZE).stream()
					.map(slot -> slot.getItem().copy()).toList());
		}
	}

	static void tick(Minecraft client) {
		if (active != null) {
			active.ticks++;
			active.poll();
		}
	}

	public static void synced() {
		// 自动放置仍走原来的 tick 回调，避免在收包时重试放置。
		if (active != null && active.screen != null && (active.menu != null || active.expected != null)) {
			active.poll();
		}
	}

	private void poll() {
		if (client.player != player || client.gameMode == null || client.getConnection() == null) {
			active = null;
			return;
		}
		if (ticks > 100 || !player.isAlive() || player.isSpectator() || GuiUtils.getCurrentScreen() != screen
				|| player.containerMenu != (menu == null ? player.inventoryMenu : menu)) {
			finish(false);
			return;
		}
		if (expected == null) {
			if (menu == null || !menu.ready) {
				return;
			}
			// 盒子被移动或内容过期时不发送点击。
			if (!ItemStack.matches(original, bag.slot().getItem()) || !bag.box().equals(menu.contents())
					|| !menu.getCarried().isEmpty() || !player.inventoryMenu.getCarried().isEmpty()
					|| !bufferIntact() || (!useCursor && !needed.test(bag))) {
				finish(false);
				return;
			}
			apply();
			expected = menu.contents();
			// 副手不在潜影盒菜单内，关盒后才会同步。
			if (bag.slot().getContainerSlot() == Inventory.SLOT_OFFHAND) {
				closeMenu();
			}
		}
		if (expected.equals(bag.slot().getItem().get(DataComponents.CONTAINER))) {
			closeMenu();
			if (!bufferIntact()) {
				finish(false);
				return;
			}
			restoreCursor();
			next();
		}
	}

	private void apply() {
		if (!useCursor) {
			action.accept(bag, menu);
			return;
		}
		int slot = menu.findSlot(player.getInventory(), buffer.getContainerSlot()).orElseThrow();
		if (buffer.hasItem()) {
			pickup(menu, slot, false);
		}
		action.accept(bag, menu);
		if (!menu.getCarried().isEmpty()) {
			pickup(menu, slot, false);
		}
		buffered = buffer.getItem().copy();
	}

	private Slot emptyCraftSlot(ItemStack stack) {
		for (int i = InventoryMenu.CRAFT_SLOT_START; i < InventoryMenu.CRAFT_SLOT_END; i++) {
			var slot = player.inventoryMenu.getSlot(i);
			if (!slot.hasItem() && slot.mayPlace(stack) && slot.getMaxStackSize(stack) >= stack.getCount()) {
				return slot;
			}
		}
		return null;
	}

	// 等待开关盒回包时，中转物品会在背包里停留数帧。优先用主背包，始终避开主手。
	static int bufferSlot(Inventory inventory, int boxSlot) {
		int selected = BundleInventory.selectedSlot(inventory);
		int hotbar = Inventory.getSelectionSize();
		for (int i = hotbar; i < Inventory.INVENTORY_SIZE; i++) {
			if (i != boxSlot && inventory.getItem(i).isEmpty()) {
				return i;
			}
		}
		int fallback = -1;
		for (int i = 0; i < hotbar; i++) {
			if (i == selected || i == boxSlot) {
				continue;
			}
			if (inventory.getItem(i).isEmpty()) {
				return i;
			}
			fallback = i;
		}
		return fallback;
	}

	// 背包和潜影盒各有自己的鼠标物品，用一个真实背包格中转。
	private boolean prepareCursor() {
		var inventory = player.inventoryMenu;
		buffered = inventory.getCarried().copy();
		if (!useCursor) {
			if (buffered.isEmpty()) {
				return true;
			}
			// Shift 转移时，将鼠标物品放在快速转移范围之外。
			buffer = emptyCraftSlot(buffered);
			if (buffer == null) {
				return false;
			}
			pickup(inventory, buffer.index, false);
			return inventory.getCarried().isEmpty() && bufferIntact();
		}
		int index = bufferSlot(player.getInventory(), bag.slot().getContainerSlot());
		if (index < 0) {
			return false;
		}
		var slot = inventory.getSlot(inventory.findSlot(player.getInventory(), index).orElseThrow());
		if (slot.hasItem()) {
			// 没有可用空格时暂存一个非主手快捷栏格，结束后原位换回。
			parkedStack = slot.getItem().copy();
			parked = emptyCraftSlot(parkedStack);
			if (parked == null) {
				return false;
			}
			swap(inventory, parked.index, index);
		}
		if (slot.hasItem()) {
			return false;
		}
		buffer = slot;
		if (!buffered.isEmpty()) {
			pickup(inventory, buffer.index, false);
		}
		return inventory.getCarried().isEmpty() && bufferIntact();
	}

	private boolean bufferIntact() {
		return (buffer == null || ItemStack.matches(buffer.getItem(), buffered))
				&& (parked == null || ItemStack.matches(parked.getItem(), parkedStack));
	}

	private void restoreCursor() {
		if (buffer == null || player.containerMenu != player.inventoryMenu) {
			return;
		}
		if (buffer.hasItem() && player.inventoryMenu.getCarried().isEmpty() && ItemStack.matches(buffer.getItem(), buffered)) {
			pickup(player.inventoryMenu, buffer.index, false);
		}
		if (parked != null && !buffer.hasItem() && ItemStack.matches(parked.getItem(), parkedStack)) {
			swap(player.inventoryMenu, parked.index, buffer.getContainerSlot());
		}
		parked = null;
		buffer = null;
	}

	private void closeMenu() {
		if (menu != null && player.containerMenu == menu) {
			player.connection.send(new ServerboundContainerClosePacket(menu.containerId));
			player.containerMenu = player.inventoryMenu;
		}
		menu = null;
	}

	private boolean finish(boolean success) {
		closeMenu();
		restoreCursor();
		active = null;
		if (screen != null) {
			BundlePanel.transferFinished(screen, success);
		}
		if (success && onSuccess != null) {
			onSuccess.run();
		} else if (!success && screen != null) {
			//#if MC >= 260100
			player.sendOverlayMessage(BundlePanel.text("shulker_failed"));
			//#else
			//$$ player.displayClientMessage(BundlePanel.text("shulker_failed"), true);
			//#endif
		}
		return success;
	}

	static void pickup(AbstractContainerMenu menu, int slot, boolean right) {
		//#if MC >= 260100
		click(menu, slot, right ? 1 : 0, ContainerInput.PICKUP);
		//#else
		//$$ click(menu, slot, right ? 1 : 0, ClickType.PICKUP);
		//#endif
	}

	static void swap(AbstractContainerMenu menu, int slot, int key) {
		//#if MC >= 260100
		click(menu, slot, key, ContainerInput.SWAP);
		//#else
		//$$ click(menu, slot, key, ClickType.SWAP);
		//#endif
	}

	//#if MC >= 260100
	static void click(AbstractContainerMenu menu, int slot, int key, ContainerInput type) {
		var client = Minecraft.getInstance();
		client.gameMode.handleContainerInput(menu.containerId, slot, key, type, client.player);
	}
	//#else
	//$$ static void click(AbstractContainerMenu menu, int slot, int key, ClickType type) {
	//$$ 	var client = Minecraft.getInstance();
	//$$ 	client.gameMode.handleInventoryMouseClick(menu.containerId, slot, key, type, client.player);
	//$$ }
	//#endif
}
