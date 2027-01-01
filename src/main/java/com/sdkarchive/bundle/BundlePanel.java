package com.sdkarchive.bundle;

import com.mojang.blaze3d.platform.InputConstants;
import com.sdkarchive.bundle.BundleInventory.Bag;
import com.sdkarchive.bundle.BundleInventory.Entry;
import com.sdkarchive.bundle.StorageActions.Amount;
import com.sdkarchive.config.ClientConfig;
import fi.dy.masa.malilib.util.GuiUtils;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.RecipeBookType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class BundlePanel {
	private static final int MAX_PENDING_CLICKS = 8;
	private static final long CLICK_TIMEOUT_NS = 2_000_000_000L;
	private static final boolean ITEM_SCROLLER = FabricLoader.getInstance().isModLoaded("itemscroller");

	private final Minecraft client;
	private final AbstractContainerScreen<?> screen;
	private final BundleInventory inventory;
	private final StorageActions actions;
	private final BundleGrid grid;
	private final Button toggle;
	private final Button selector;
	private final Button sort;
	private final Button stacking;
	private final Button previous;
	private final Button next;
	private final EditBox search;
	private final List<AbstractWidget> controls;
	private Bag selected;
	private boolean open;
	private boolean recipeBookWasOpen;
	private int capturedButton = -1;
	private boolean dropHeld;
	private Click lastClick;
	private TerminalDrag drag;
	private final ArrayDeque<PendingClick> pending = new ArrayDeque<>();
	private ItemStack cursorItem = ItemStack.EMPTY;

	// 袋内物品取出后会重新排列，双击以第一次点击的物品为准。
	private record Click(int cell, Slot slot, ItemStack stack, long time) {
	}

	private record PendingClick(Entry quickTake, BooleanSupplier valid, BooleanSupplier execute) {
	}

	public static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(ShulkerTransfer::tick);
		// 仅在功能开启时为玩家背包添加控件。
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (screen instanceof InventoryScreen || screen instanceof CraftingScreen) {
				var container = (AbstractContainerScreen<?>) screen;
				if (ClientConfig.BUNDLE_UI.getBooleanValue()) {
					new BundlePanel(client, container, false).attach();
				}
				if (ClientConfig.SHULKER_UI.getBooleanValue() && ShulkerTransfer.available()) {
					new BundlePanel(client, container, true).attach();
				}
			}
		});
	}

	private static BundlePanel findPanel(Screen screen, boolean shulkers) {
		if (screen instanceof AbstractContainerScreen<?>) {
			for (var child : screen.children()) {
				if (child instanceof BundleGrid grid && grid.panel.inventory.shulkers == shulkers) {
					return grid.panel;
				}
			}
		}
		return null;
	}

	public static boolean toggleOn(Screen screen, boolean shulkers) {
		var panel = findPanel(screen, shulkers);
		return panel != null && !(screen.getFocused() instanceof EditBox) && panel.toggle();
	}

	static void transferFinished(Screen screen, boolean success) {
		var panel = findPanel(screen, true);
		if (panel != null) {
			panel.continueClicks(success);
		}
	}

	private void cancelPending() {
		cancelDrag();
		lastClick = null;
		pending.clear();
	}

	private void continueClicks(boolean success) {
		grid.clearPressed();
		cursorItem = ItemStack.EMPTY;
		if (!success) {
			cancelPending();
			return;
		}
		refresh();
		while (!ShulkerTransfer.busy() && !pending.isEmpty()) {
			var click = pending.removeFirst();
			if (!open || !click.valid().getAsBoolean() || !click.execute().getAsBoolean()) {
				cancelPending();
			}
		}
	}

	// 仅合并队首连续的同盒操作，保留跨盒和双击的原顺序。
	private Entry nextTake(Bag bag) {
		var next = pending.peekFirst();
		if (next == null || next.quickTake() == null || next.quickTake().bag() != bag || !next.valid().getAsBoolean()) {
			return null;
		}
		return pending.removeFirst().quickTake();
	}

	private BundlePanel(Minecraft client, AbstractContainerScreen<?> screen, boolean shulkers) {
		this.client = client;
		this.screen = screen;
		inventory = new BundleInventory(client, screen.getMenu(), shulkers);
		actions = shulkers ? new ShulkerActions(client, screen.getMenu(), inventory, this::nextTake)
				: new BundleActions(client, screen.getMenu(), inventory);
		// 根据原版背包左侧的剩余宽度计算列数。
		int left = (screen.width - 176) / 2;
		int top = (screen.height - 166) / 2;
		int columns = Math.clamp((left - 17) / 18, 3, 9);
		int width = columns * 18;
		int x = left - width - 10;
		grid = new BundleGrid(this, screen, x - 7, top, columns);
		toggle = new BundleButton(left, top - 22, shulkers, button -> toggle());
		int buttonWidth = (grid.getWidth() - 2) / 2;
		sort = Button.builder(Component.empty(), button -> cycleSort(true))
				.bounds(grid.getX(), top - 22, buttonWidth, 20).build();
		stacking = Button.builder(Component.empty(), button -> {
			ClientConfig.toggleStacking();
			updateResults(true);
		}).bounds(grid.getX() + buttonWidth + 2, top - 22, buttonWidth, 20).build();
		selector = Button.builder(Component.empty(), button -> cycleBag(1))
				.bounds(x, top + 6, width, 18).build();
		search = new EditBox(client.font, x + 1, top + 27, width - 2, 16, text("search"));
		search.setHint(text("search"));
		search.setResponder(value -> updateResults(true));
		previous = Button.builder(Component.literal("<"), button -> turnPage(-1))
				.bounds(x, top + 142, 14, 18).build();
		next = Button.builder(Component.literal(">"), button -> turnPage(1))
				.bounds(x + width - 14, top + 142, 14, 18).build();
		controls = List.of(sort, stacking, selector, search, previous, next);
	}

	static MutableComponent text(String key, Object... args) {
		return Component.translatable("sdk-client.bundle." + key, args);
	}

	private void attach() {
		//#if MC >= 260100
		var widgets = Screens.getWidgets(screen);
		//#else
		//$$ var widgets = Screens.getButtons(screen);
		//#endif
		widgets.add(toggle);
		widgets.add(grid);
		widgets.addAll(controls);
		setOpen(false);
		refresh();
		recipeBookWasOpen = recipeBookOpen();
		ScreenEvents.afterTick(screen).register(ignored -> {
			if (drag != null && !drag.held()) {
				cancelDrag();
			}
			checkRecipeBook();
			refresh();
		});
		// 只拦截面板已处理的输入，其余交给原版和其他模组。
		//#if MC >= 12109
		ScreenMouseEvents.allowMouseClick(screen).register((s, event) ->
				!click(event.x(), event.y(), event.button(), event.hasShiftDown(), event.hasControlDown(),
						mapping -> mapping.matchesMouse(event), widget -> widget.mouseClicked(event, false)));
		ScreenMouseEvents.allowMouseRelease(screen).register((s, event) -> !release(event.x(), event.y(), event.button()));
		ScreenKeyboardEvents.allowKeyPress(screen).register((s, key) ->
				!keyPressed(key.isEscape(), key.isConfirmation(), key.hasControlDown(), mapping -> mapping.matches(key),
						() -> search.keyPressed(key)));
		ScreenKeyboardEvents.beforeKeyRelease(screen).register((s, key) -> {
			if (client.options.keyDrop.matches(key)) {
				dropHeld = false;
			}
		});
		//#else
		//$$ ScreenMouseEvents.allowMouseClick(screen).register((s, x, y, button) ->
		//$$ 		!click(x, y, button, Screen.hasShiftDown(), Screen.hasControlDown(),
		//$$ 				mapping -> mapping.matchesMouse(button), widget -> widget.mouseClicked(x, y, button)));
		//$$ ScreenMouseEvents.allowMouseRelease(screen).register((s, x, y, button) -> !release(x, y, button));
		//$$ ScreenKeyboardEvents.allowKeyPress(screen).register((s, key, scan, mods) ->
		//$$ 		!keyPressed(key == InputConstants.KEY_ESCAPE, key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER,
		//$$ 				Screen.hasControlDown(), mapping -> mapping.matches(key, scan), () -> search.keyPressed(key, scan, mods)));
		//$$ ScreenKeyboardEvents.beforeKeyRelease(screen).register((s, key, scan, mods) -> {
		//$$ 	if (client.options.keyDrop.matches(key, scan)) {
		//$$ 		dropHeld = false;
		//$$ 	}
		//$$ });
		//#endif
		ScreenMouseEvents.allowMouseScroll(screen).register((s, x, y, horizontal, vertical) -> {
			if (!open || !grid.contains(x, y)) {
				return !ShulkerTransfer.busy() || !inventory.shulkers;
			}
			if (vertical != 0) {
				int direction = vertical < 0 ? 1 : -1;
				if (sort.isMouseOver(x, y)) {
					cycleSort(direction > 0);
				} else if (selector.isMouseOver(x, y)) {
					cycleBag(direction);
				} else if (ITEM_SCROLLER && grid.entry(grid.indexAt(x, y)) != null && ItemScrollerCompat.scrollAmount() != null) {
					// 高精度滚轮的零碎增量由 MaLiLib 累积，等待整格事件，避免同时翻页。
					return false;
				} else {
					turnPage(direction);
				}
			}
			return false;
		});
	}

	private boolean hasButton() {
		return (inventory.shulkers ? ClientConfig.SHULKER_UI : ClientConfig.BUNDLE_UI).getBooleanValue()
				&& !inventory.bags().isEmpty();
	}

	private boolean onToggle(double x, double y) {
		return hasButton() && toggle.getRectangle().containsPoint((int) x, (int) y);
	}

	private boolean refresh() {
		if (ShulkerTransfer.busy()) {
			return true;
		}
		boolean changed = inventory.refresh();
		show(toggle, hasButton());
		if (inventory.shulkers) {
			boolean besideBundle = screen.children().stream().anyMatch(child ->
					child instanceof BundleGrid other && !other.panel.inventory.shulkers && other.panel.hasButton());
			toggle.setX((screen.width - 176) / 2 + (besideBundle ? 22 : 0));
		}
		toggle.active = client.player != null;
		if (open && (!hasButton() || !toggle.isActive())) {
			setOpen(false);
		}
		if (changed && selected != null) {
			// 按槽位保留选择，袋子移走后回到全部。
			var slot = selected.slot();
			selected = inventory.bags().stream().filter(bag -> bag.slot() == slot).findFirst().orElse(null);
			if (selected == null) {
				cancelDrag();
			}
		}
		if (open && changed) {
			updateResults(false);
		}
		return changed;
	}

	private boolean recipeBookOpen() {
		return client.player != null && client.player.getRecipeBook().isOpen(RecipeBookType.CRAFTING);
	}

	// 打开配方书时先收起已展开的终端，反向与打开终端时关闭配方书对应。
	private void checkRecipeBook() {
		boolean openBook = recipeBookOpen();
		if (openBook && !recipeBookWasOpen && open) {
			setOpen(false);
		}
		recipeBookWasOpen = openBook;
	}

	private boolean toggle() {
		refresh();
		if (ShulkerTransfer.busy() || !hasButton() || !toggle.isActive()) {
			return false;
		}
		if (!open && inventory.shulkers) {
			closeRecipeBook(client);
		}
		setOpen(!open);
		return true;
	}

	// 关闭配方书时同步恢复界面位置，兼容有独立配方书组件的版本。
	static void closeRecipeBook(Minecraft client) {
		var player = client.player;
		if (player == null || !player.getRecipeBook().isOpen(RecipeBookType.CRAFTING)) {
			return;
		}
		var screen = GuiUtils.getCurrentScreen();
		Object component = null;
		if (screen != null) {
			try {
				component = screen.getClass().getMethod("getRecipeBookComponent").invoke(screen);
			} catch (ReflectiveOperationException ignored) {
				component = fieldValue(screen, "recipeBookComponent");
			}
		}
		if (component == null) {
			player.getRecipeBook().setOpen(RecipeBookType.CRAFTING, false);
			return;
		}
		try {
			if (Boolean.TRUE.equals(component.getClass().getMethod("isVisible").invoke(component))) {
				component.getClass().getMethod("toggleVisibility").invoke(component);
			}
		} catch (ReflectiveOperationException e) {
			player.getRecipeBook().setOpen(RecipeBookType.CRAFTING, false);
		}
		if (screen != null) {
			try {
				screen.getClass().getMethod("updateScreenPositions").invoke(screen);
			} catch (ReflectiveOperationException ignored) {
				try {
					int left = (int) component.getClass().getMethod("updateScreenPosition", int.class, int.class)
							.invoke(component, screen.width, 176);
					var field = findField(screen.getClass(), "leftPos");
					if (field != null) {
						field.setAccessible(true);
						field.setInt(screen, left);
					}
				} catch (ReflectiveOperationException ignoredAgain) {
				}
			}
		}
	}

	private static Object fieldValue(Object target, String name) {
		var field = findField(target.getClass(), name);
		if (field == null) {
			return null;
		}
		try {
			field.setAccessible(true);
			return field.get(target);
		} catch (ReflectiveOperationException e) {
			return null;
		}
	}

	private static Field findField(Class<?> type, String name) {
		for (Class<?> current = type; current != null; current = current.getSuperclass()) {
			try {
				return current.getDeclaredField(name);
			} catch (NoSuchFieldException ignored) {
			}
		}
		return null;
	}

	private void setOpen(boolean value) {
		open = value;
		show(grid, open);
		controls.forEach(widget -> show(widget, open));
		toggle.setMessage(text(inventory.shulkers ? (open ? "close_shulkers" : "shulkers") : (open ? "close" : "toggle")));
		if (open) {
			// 两个终端共用同一块区域。
			for (var child : screen.children()) {
				if (child instanceof BundleGrid other && other != grid && other.panel.open) {
					other.panel.setOpen(false);
				}
			}
			updateResults(true);
		} else {
			cancelPending();
			clearFocus();
		}
	}

	private void cycleBag(int direction) {
		List<Bag> bags = inventory.bags();
		// 0 表示全部，单袋编号从 1 开始。
		int current = selected == null ? 0 : selected.number();
		int index = Math.floorMod(current + direction, bags.size() + 1);
		selected = index == 0 ? null : bags.get(index - 1);
		updateResults(true);
	}

	private void cycleSort(boolean forward) {
		ClientConfig.cycleSort(forward);
		updateResults(true);
	}

	private void updateResults(boolean reset) {
		if (reset) {
			cancelDrag();
			lastClick = null;
		}
		List<Bag> bags = inventory.bags();
		sort.setMessage(Component.literal(ClientConfig.SORT.getOptionListValue().getDisplayName()));
		stacking.setMessage(text(ClientConfig.STACK_ITEMS.getBooleanValue() ? "stacked" : "separate"));
		grid.setResults(inventory.search(selected, search.getValue()), reset);
		if (selected == null) {
			selector.setMessage(text("all", bags.size()));
		} else if (inventory.shulkers) {
			long used = selected.items().stream().filter(stack -> !stack.isEmpty()).count();
			selector.setMessage(Component.literal("#" + selected.number() + " " + used + "/" + BundleInventory.BOX_SIZE));
		} else {
			var stack = selected.slot().getItem();
			int percent = Math.round(BundleItem.getFullnessDisplay(stack) * 100);
			selector.setMessage(Component.literal("#" + selected.number() + " " + percent + "%"));
		}
		turnPage(0);
	}

	private void turnPage(int direction) {
		if (direction != 0) {
			cancelDrag();
			lastClick = null;
		}
		grid.page = Math.clamp(grid.page + direction, 0, grid.pages() - 1);
		previous.active = grid.page > 0;
		next.active = grid.page + 1 < grid.pages();
	}

	private boolean click(double x, double y, int button, boolean shift, boolean control,
			Predicate<KeyMapping> matches, Consumer<AbstractWidget> dispatch) {
		cancelDrag();
		capturedButton = -1;
		Click prior = lastClick;
		lastClick = null;
		boolean left = button == InputConstants.MOUSE_BUTTON_LEFT;
		boolean right = button == InputConstants.MOUSE_BUTTON_RIGHT;
		boolean busy = ShulkerTransfer.busy();
		if (busy && !inventory.shulkers) {
			return false;
		}
		if (busy && !ShulkerTransfer.waiting(screen)) {
			return true;
		}
		if (open && ITEM_SCROLLER && ItemScrollerCompat.click(this, x, y, button)) {
			capturedButton = button;
			clearFocus();
			return true;
		}
		// 只识别普通双击收集，Shift 每次点击独立处理。
		if (open && left && !shift && prior != null && doubleClick(prior, x, y)) {
			if (busy) {
				enqueue(() -> finishDoubleClick(prior));
			} else if (!finishDoubleClick(prior)) {
				return false;
			}
			capturedButton = button;
			return true;
		}
		grid.insertFailed = false;
		if (!search.isMouseOver(x, y)) {
			clearFocus();
		}
		if (busy) {
			capturedButton = button;
			if (open && !clickControl(x, y, right, dispatch) && (left || right)) {
				queueClick(x, y, left, shift);
			}
			return true;
		}
		boolean onToggle = onToggle(x, y);
		if (!onToggle && !open) {
			return false;
		}
		if (!onToggle && !grid.contains(x, y)) {
			if (!left && !right) {
				return false;
			}
			Slot slot = playerSlot(x, y);
			if (slot == null || !playerClick(slot, left, shift)) {
				return false;
			}
			capturedButton = button;
			refresh();
			return true;
		}
		capturedButton = button;
		// 内容刚发生变化时，跳过本次点击以免取错物品。
		if (refresh() || !toggle.isActive()) {
			return true;
		}
		if (onToggle) {
			dispatch.accept(toggle);
			return true;
		}
		if (clickControl(x, y, right, dispatch)) {
			return true;
		}
		int index = grid.indexAt(x, y);
		if (index >= 0) {
			if (left || right) {
				gridClick(grid.entry(index), grid.cellOnPage(index), left, shift);
			} else {
				shortcut(index, matches, control, false);
			}
			grid.markPressed(index);
			refresh();
		}
		return true;
	}

	private boolean clickControl(double x, double y, boolean right, Consumer<AbstractWidget> dispatch) {
		for (var widget : controls) {
			if (widget.isMouseOver(x, y)) {
				if (widget == sort && right) {
					cycleSort(false);
					return true;
				}
				if (widget == search) {
					screen.setFocused(search);
					if (right) {
						search.setValue("");
						return true;
					}
				}
				dispatch.accept(widget);
				return true;
			}
		}
		return false;
	}

	// 只短暂保留当前视图内的点击，过期或目标变化就停下。
	private void enqueue(BooleanSupplier click) {
		enqueue(null, click);
	}

	private void enqueue(Entry quickTake, BooleanSupplier click) {
		if (pending.size() >= MAX_PENDING_CLICKS) {
			lastClick = null;
			return;
		}
		long time = System.nanoTime();
		var target = selected == null ? null : selected.slot();
		String query = search.getValue();
		boolean stacked = ClientConfig.STACK_ITEMS.getBooleanValue();
		pending.add(new PendingClick(quickTake, () -> System.nanoTime() - time < CLICK_TIMEOUT_NS
				&& target == (selected == null ? null : selected.slot())
				&& stacked == ClientConfig.STACK_ITEMS.getBooleanValue()
				&& query.equals(search.getValue()), click));
	}

	private void queueClick(double x, double y, boolean left, boolean shift) {
		int index = grid.indexAt(x, y);
		if (index < 0) {
			queuePlayerClick(playerSlot(x, y), left, shift);
			return;
		}
		var cursor = cursorItem;
		var entry = grid.entry(index);
		if (pending.size() >= MAX_PENDING_CLICKS || (entry == null && (shift || cursor.isEmpty()))) {
			return;
		}
		grid.markPressed(index);
		if (left && entry != null && !shift && cursor.isEmpty()) {
			lastClick = new Click(grid.cellOnPage(index), null, entry.stack(), System.nanoTime());
		}
		enqueue(shift ? entry : null, () -> {
			var current = entry == null ? null : grid.resolve(entry);
			var carried = screen.getMenu().getCarried();
			if (!shift && !ItemStack.isSameItemSameComponents(cursor, carried)) {
				return false;
			}
			// 右键连存会改变数量，取出时则要求整组完全匹配。
			if (entry != null && (current == null || ((shift || cursor.isEmpty())
					&& !ItemStack.matches(entry.stack(), current.stack())))) {
				return false;
			}
			gridClick(current, -1, left, shift);
			return !grid.insertFailed;
		});
	}

	Slot playerSlot(double x, double y) {
		return actions.slotAt(x - (screen.width - 176) / 2, y - (screen.height - 166) / 2);
	}

	boolean isOpen() {
		return open;
	}

	boolean moveTarget(double x, double y, Slot slot, Amount amount) {
		return slot == null ? grid.indexAt(x, y) >= 0 : amount == Amount.ALL || !slot.hasItem() || actions.canStore(slot);
	}

	boolean startMove(double x, double y, Amount amount, BooleanSupplier held) {
		if (!open || !screen.getMenu().getCarried().isEmpty() || !cursorItem.isEmpty()) {
			return false;
		}
		cancelDrag();
		lastClick = null;
		grid.insertFailed = false;
		if (amount == Amount.ALL) {
			moveItems(grid.indexAt(x, y), playerSlot(x, y), true, amount);
			return true;
		}
		if (ShulkerTransfer.busy() ? !ShulkerTransfer.waiting(screen) || pending.size() >= MAX_PENDING_CLICKS
				: refresh() || !open) {
			return true;
		}
		// 空格也可作为拖动起点，划过有物品的格子时再转移。
		drag = new TerminalDrag(grid, actions, grid.indexAt(x, y) >= 0, x, y, amount, held);
		moveDrag(x, y);
		return true;
	}

	boolean ownsClick(boolean shift) {
		double x = mouseX();
		double y = mouseY();
		if (capturedButton != -1 || onToggle(x, y)) {
			return true;
		}
		return open && (ShulkerTransfer.busy() || grid.contains(x, y) || (shift && playerSlot(x, y) != null));
	}

	boolean scrollItems(double x, double y, boolean away, Amount amount) {
		var slot = playerSlot(x, y);
		int index = grid.indexAt(x, y);
		if (slot == null ? grid.entry(index) == null : !slot.hasItem() || !moveTarget(x, y, slot, amount)) {
			return false;
		}
		moveItems(index, slot, away, amount);
		return true;
	}

	private void moveItems(int index, Slot slot, boolean away, Amount amount) {
		if (drag != null || !screen.getMenu().getCarried().isEmpty()) {
			return;
		}
		var entry = grid.entry(index);
		lastClick = null;
		if (ShulkerTransfer.busy()) {
			if (ShulkerTransfer.waiting(screen) && cursorItem.isEmpty()) {
				var original = slot == null ? ItemStack.EMPTY : slot.getItem().copy();
				enqueue(() -> {
					var current = entry == null ? null : grid.resolve(entry);
					boolean sameItem = slot == null ? current != null : ItemStack.isSameItemSameComponents(slot.getItem(), original);
					if (!screen.getMenu().getCarried().isEmpty() || (amount != Amount.ALL && !sameItem)) {
						return false;
					}
					transfer(current, slot, away, amount);
					return true;
				});
			}
		} else if (!refresh() && open) {
			transfer(entry, slot, away, amount);
			if (entry != null) {
				grid.markPressed(index);
			}
			refresh();
		}
	}

	private void transfer(Entry entry, Slot slot, boolean away, Amount amount) {
		var item = slot != null ? slot.getItem() : entry != null ? entry.stack() : ItemStack.EMPTY;
		boolean taking = slot == null ? away : !away;
		if (amount == Amount.MATCHING || amount == Amount.ALL) {
			var filter = amount == Amount.ALL ? null : item;
			if (taking) {
				actions.quickTake(grid.matching(filter), amount, null);
			} else {
				actions.storeSlots(selected, actions.matchingSlots(filter), amount);
			}
		} else if (taking) {
			var source = entry != null ? entry : grid.matching(item).stream().findFirst().orElse(null);
			if (source != null && source.canTake()) {
				actions.quickTake(List.of(source), amount, amount == Amount.ONE ? slot : null);
			}
		} else {
			var source = slot != null ? slot : actions.matchingSource(item);
			if (!actions.canStore(source)) {
				return;
			}
			if (amount == Amount.ONE && entry != null && !ClientConfig.STACK_ITEMS.getBooleanValue()) {
				actions.storeOne(entry, source);
			} else {
				actions.storeSlots(selected, List.of(source), amount);
			}
		}
	}

	private void queuePlayerClick(Slot slot, boolean left, boolean shift) {
		if (slot == null || BundleInventory.isBox(slot.getItem())) {
			return;
		}
		var stack = ShulkerTransfer.isBuffer(slot) ? ItemStack.EMPTY : slot.getItem().copy();
		var cursor = cursorItem;
		if (shift && !stack.isEmpty()) {
			enqueue(() -> ItemStack.matches(stack, slot.getItem()) && playerClick(slot, false, true));
		} else if (!shift && !cursor.isEmpty()) {
			// 取出后直接点背包放下，光标和目标都要匹配。
			enqueue(() -> {
				if (!ItemStack.isSameItemSameComponents(cursor, screen.getMenu().getCarried())
						|| !ItemStack.matches(stack, slot.getItem()) || !slot.mayPlace(cursor)
						|| !slot.allowModification(client.player)) {
					return false;
				}
				ShulkerTransfer.pickup(screen.getMenu(), slot.index, !left);
				return true;
			});
		}
	}

	private boolean doubleClick(Click prior, double x, double y) {
		if (System.nanoTime() - prior.time() >= 250_000_000L) {
			return false;
		}
		if (prior.slot() != null) {
			return prior.slot() == playerSlot(x, y);
		}
		// 取走末页最后一组会自动退页，按屏幕上的格位判断。
		int index = grid.indexAt(x, y);
		return index >= 0 && prior.cell() == grid.cellOnPage(index);
	}

	private boolean finishDoubleClick(Click prior) {
		refresh();
		if (!open) {
			return true;
		}
		var carried = screen.getMenu().getCarried();
		if (ItemStack.isSameItemSameComponents(carried, prior.stack())) {
			var matches = grid.matching(carried);
			if (matches.isEmpty() && prior.slot() != null) {
				return false;
			}
			actions.collect(matches);
		}
		refresh();
		return true;
	}

	private boolean playerClick(Slot slot, boolean left, boolean shift) {
		var carried = screen.getMenu().getCarried();
		if ((!shift && !carried.isEmpty()) || !slot.hasItem()
				|| (inventory.shulkers ? BundleInventory.isBox(slot.getItem()) : slot.getItem().getItem() instanceof BundleItem)) {
			return false;
		}
		if (left && !shift) {
			lastClick = new Click(-1, slot, slot.getItem().copy(), System.nanoTime());
		}
		// 普通点击和拖动仍交给原版背包。
		if (!shift) {
			return false;
		}
		if (!refresh() && open) {
			actions.storeSlots(selected, List.of(slot), Amount.STACK);
		}
		return true;
	}

	private void gridClick(Entry entry, int cell, boolean left, boolean shift) {
		var carried = screen.getMenu().getCarried();
		if (inventory.shulkers && !shift) {
			// 取出或交换后只接受与目标物品一致的后续放置。
			cursorItem = entry != null && !ItemStack.isSameItemSameComponents(carried, entry.stack())
					? entry.stack() : carried.copy();
		}
		if (!shift && !carried.isEmpty()) {
			// 合并格可能有多个来源，存回同类时优先寻找可补齐的格子。
			if (entry != null && ClientConfig.STACK_ITEMS.getBooleanValue()
					&& ItemStack.isSameItemSameComponents(entry.stack(), carried)) {
				entry = null;
			}
			grid.insertFailed = !actions.place(selected, entry, !left);
		} else if (entry != null && entry.canTake()) {
			if (!shift && left && cell >= 0) {
				lastClick = new Click(cell, null, entry.stack(), System.nanoTime());
			}
			if (shift) {
				actions.quickTake(List.of(entry), Amount.STACK, null);
			} else {
				actions.pickup(entry, !left);
			}
		}
		if (!ShulkerTransfer.busy()) {
			cursorItem = ItemStack.EMPTY;
		}
	}

	private boolean release(double x, double y, int button) {
		// 拦截对应的松开事件，避免原版判定为背包外丢弃。
		if (button == capturedButton) {
			capturedButton = -1;
			cancelDrag();
			return true;
		}
		// 让潜影盒面板收到自己捕获的松开事件。
		return ShulkerTransfer.busy() ? inventory.shulkers : open && grid.contains(x, y) || onToggle(x, y);
	}

	boolean taking() {
		return drag != null && drag.taking;
	}

	boolean drag(double x, double y) {
		if (drag == null) {
			return false;
		}
		if (!drag.held()) {
			cancelDrag();
		} else {
			moveDrag(x, y);
		}
		return true;
	}

	private void moveDrag(double x, double y) {
		var current = drag;
		if (!current.move(x, y)) {
			return;
		}
		if (ShulkerTransfer.busy()) {
			// 松键后仍执行已划过的格子，沿用队列的超时和筛选条件校验。
			enqueue(() -> transferDrag(current));
		} else {
			transferDrag(current);
		}
	}

	private boolean transferDrag(TerminalDrag current) {
		if (!open || !screen.getMenu().getCarried().isEmpty()) {
			cancelDrag();
			return false;
		}
		current.transfer(selected);
		refresh();
		return true;
	}

	private void cancelDrag() {
		if (drag != null) {
			drag = null;
			grid.endDrag();
			if (open) {
				turnPage(0);
			}
		}
	}

	double mouseX() {
		var window = client.getWindow();
		//#if MC >= 12105
		return client.mouseHandler.getScaledXPos(window);
		//#else
		//$$ return client.mouseHandler.xpos() * screen.width / window.getScreenWidth();
		//#endif
	}

	double mouseY() {
		var window = client.getWindow();
		//#if MC >= 12105
		return client.mouseHandler.getScaledYPos(window);
		//#else
		//$$ return client.mouseHandler.ypos() * screen.height / window.getScreenHeight();
		//#endif
	}

	private boolean keyPressed(boolean escape, boolean enter, boolean control, Predicate<KeyMapping> matches, Runnable input) {
		if (!open) {
			return inventory.shulkers && ShulkerTransfer.busy();
		}
		if (search.isFocused()) {
			if (escape || enter) {
				clearFocus();
			} else {
				input.run();
			}
			return true;
		}
		if (ShulkerTransfer.busy()) {
			if (escape) {
				cancelPending();
			}
			return true;
		}
		if (escape) {
			setOpen(false);
			return true;
		}
		if (screen.getFocused() instanceof EditBox || matches.test(client.options.keyInventory)) {
			return false;
		}
		int index = grid.indexAt(mouseX(), mouseY());
		return index >= 0 && shortcut(index, matches, control, true);
	}

	private boolean shortcut(int index, Predicate<KeyMapping> matches, boolean control, boolean keyboard) {
		// 跟随玩家重绑的快捷栏、副手和丢弃键。
		var options = client.options;
		int target = -1;
		if (matches.test(options.keySwapOffhand)) {
			target = Inventory.SLOT_OFFHAND;
		} else {
			for (int i = 0; i < options.keyHotbarSlots.length; i++) {
				if (matches.test(options.keyHotbarSlots[i])) {
					target = i;
					break;
				}
			}
		}
		if (target == -1 && !matches.test(options.keyDrop)) {
			return false;
		}
		lastClick = null;
		if (!screen.getMenu().getCarried().isEmpty() || refresh() || !open) {
			return true;
		}
		if (target != -1) {
			actions.swap(selected, grid.entry(index), target);
		} else if (!keyboard || !dropHeld) {
			// 长按丢弃键时，防止下一组补位后被连续丢出。
			dropHeld = keyboard;
			actions.drop(grid.entry(index), control);
		}
		refresh();
		return true;
	}

	private void clearFocus() {
		if (screen.getFocused() == search) {
			screen.setFocused(null);
		}
	}

	private static void show(AbstractWidget widget, boolean visible) {
		//#if MC >= 260400
		widget.setVisible(visible);
		//#else
		//$$ widget.visible = visible;
		//#endif
	}
}
