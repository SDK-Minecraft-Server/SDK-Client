package com.sdkarchive.bundle;

import com.sdkarchive.bundle.StorageActions.Amount;
import fi.dy.masa.itemscroller.config.Configs;
import fi.dy.masa.itemscroller.config.Hotkeys;
import fi.dy.masa.itemscroller.util.InputUtils;
import fi.dy.masa.malilib.config.options.ConfigHotkey;
import fi.dy.masa.malilib.hotkeys.IKeybind;
import fi.dy.masa.malilib.hotkeys.KeyAction;
import fi.dy.masa.malilib.util.GuiUtils;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.inventory.Slot;

import java.util.List;

// 仅从可选的 Item Scroller Mixin 或确认已安装的分支调用。
public final class ItemScrollerCompat {
	private ItemScrollerCompat() {}

	private static BundlePanel panel() {
		if (GuiUtils.getCurrentScreen() instanceof InventoryScreen screen) {
			for (var child : screen.children()) {
				if (child instanceof BundleGrid grid && grid.panel.isOpen()) {
					return grid.panel;
				}
			}
		}
		return null;
	}

	private static boolean enabled() {
		return GuiUtils.getCurrentScreen() instanceof InventoryScreen screen
				&& Configs.Generic.MOD_MAIN_TOGGLE.getBooleanValue()
				&& !Configs.GUI_BLACKLIST.contains(screen.getClass().getName())
				&& !InputUtils.isRecipeViewOpen();
	}

	private enum Direction { BOTH, UP, DOWN }

	private static boolean blacklisted(Slot slot) {
		return slot != null && Configs.SLOT_BLACKLIST.contains(slot.getClass().getName());
	}

	private record Binding(ConfigHotkey hotkey, Amount amount, Direction direction) {
		boolean applies(boolean fromPanel) {
			return direction == Direction.BOTH || (direction == Direction.DOWN) == fromPanel;
		}
	}

	// W/S 按物品滚轮的纵向移动语义处理，终端在上、玩家背包在下。
	private static final List<Binding> MOVES = List.of(
			new Binding(Hotkeys.KEY_MOVE_EVERYTHING, Amount.ALL, Direction.BOTH),
			new Binding(Hotkeys.KEY_WS_MOVE_UP_MATCHING, Amount.MATCHING, Direction.UP),
			new Binding(Hotkeys.KEY_WS_MOVE_DOWN_MATCHING, Amount.MATCHING, Direction.DOWN),
			new Binding(Hotkeys.KEY_WS_MOVE_UP_STACKS, Amount.STACK, Direction.UP),
			new Binding(Hotkeys.KEY_WS_MOVE_DOWN_STACKS, Amount.STACK, Direction.DOWN),
			new Binding(Hotkeys.KEY_WS_MOVE_UP_LEAVE_ONE, Amount.LEAVE_ONE, Direction.UP),
			new Binding(Hotkeys.KEY_WS_MOVE_DOWN_LEAVE_ONE, Amount.LEAVE_ONE, Direction.DOWN),
			new Binding(Hotkeys.KEY_WS_MOVE_UP_SINGLE, Amount.ONE, Direction.UP),
			new Binding(Hotkeys.KEY_WS_MOVE_DOWN_SINGLE, Amount.ONE, Direction.DOWN),
			new Binding(Hotkeys.KEY_DRAG_MATCHING, Amount.MATCHING, Direction.BOTH),
			new Binding(Hotkeys.KEY_DRAG_MOVE_ONE, Amount.ONE, Direction.BOTH),
			new Binding(Hotkeys.KEY_DRAG_LEAVE_ONE, Amount.LEAVE_ONE, Direction.BOTH),
			new Binding(Hotkeys.KEY_DRAG_FULL_STACKS, Amount.STACK, Direction.BOTH));

	private static boolean dropAllBound(int button) {
		if (!Configs.Toggles.DROP_MATCHING.getBooleanValue()) {
			return false;
		}
		var key = Hotkeys.DROP_ALL_MATCHING.getKeybind();
		// MaLiLib 将鼠标键保存为原版按键编号减 100。
		return key.isKeybindHeld() && key.getKeys().contains(button - 100);
	}

	private static boolean dropAllHeld() {
		return Configs.Toggles.DROP_MATCHING.getBooleanValue()
				&& Hotkeys.DROP_ALL_MATCHING.getKeybind().isKeybindHeld();
	}

	static boolean click(BundlePanel panel, double x, double y, int button) {
		var slot = panel.playerSlot(x, y);
		if (!enabled() || blacklisted(slot)) {
			return false;
		}
		for (var move : MOVES) {
			var key = move.hotkey().getKeybind();
			// MaLiLib 将鼠标键保存为原版按键编号减 100。
			if (key.isKeybindHeld() && key.getKeys().contains(button - 100) && panel.moveTarget(x, y, slot, move.amount())) {
				// 没有该方向的目标时，不能把 W/S 组合键当成普通拿取或 Shift 转移。
				return !move.applies(slot == null) || panel.startMove(x, y, move.amount(), () -> enabled() && key.isKeybindHeld());
			}
		}
		return dropAllBound(button) && panel.dropAllMatching(x, y);
	}

	public static boolean ownsClick() {
		if (GuiUtils.getCurrentScreen() instanceof InventoryScreen screen) {
			//#if MC >= 260400
			boolean shift = fi.dy.masa.malilib.util.input.InputUtils.isShiftDown();
			//#else
			//$$ boolean shift = fi.dy.masa.malilib.gui.GuiBase.isShiftDown();
			//#endif
			boolean moving = enabled() && MOVES.stream().anyMatch(move -> move.hotkey().getKeybind().isKeybindHeld());
			boolean dropping = enabled() && dropAllHeld();
			for (var child : screen.children()) {
				if (child instanceof BundleGrid grid && grid.panel.ownsClick(shift || moving
						|| (dropping && grid.panel.overGrid(grid.panel.mouseX(), grid.panel.mouseY())))) {
					return true;
				}
			}
		}
		return false;
	}

	// null 交回物品滚轮，false 让鼠标事件继续送到 Fabric，纯键盘绑定在这里执行。
	public static Boolean onKey(KeyAction action, IKeybind key) {
		var panel = panel();
		if (panel == null || !enabled()) {
			return null;
		}
		for (var move : MOVES) {
			if (key != move.hotkey().getKeybind()) {
				continue;
			}
			double x = panel.mouseX();
			double y = panel.mouseY();
			var slot = panel.playerSlot(x, y);
			if (blacklisted(slot) || !panel.moveTarget(x, y, slot, move.amount())) {
				break;
			}
			if (!move.applies(slot == null)) {
				// 背包内部向下移动仍由物品滚轮处理。
				return slot == null || ShulkerTransfer.busy() ? false : null;
			}
			if (action == KeyAction.PRESS && key.getKeys().stream().noneMatch(code -> code < 0)) {
				if (GuiUtils.getCurrentScreen().getFocused() instanceof EditBox) {
					return false;
				}
				return panel.startMove(x, y, move.amount(), () -> enabled() && key.isKeybindHeld());
			}
			return false;
		}
		if (key == Hotkeys.DROP_ALL_MATCHING.getKeybind() && dropAllHeld()) {
			double x = panel.mouseX();
			double y = panel.mouseY();
			if (!panel.overGrid(x, y)) {
				return null;
			}
			if (action == KeyAction.PRESS && key.getKeys().stream().noneMatch(code -> code < 0)) {
				if (GuiUtils.getCurrentScreen().getFocused() instanceof EditBox) {
					return false;
				}
				return panel.dropAllMatching(x, y);
			}
			return false;
		}
		return ShulkerTransfer.busy() ? false : null;
	}

	public static boolean drag(double x, double y) {
		var panel = panel();
		if (panel == null) {
			return false;
		}
		return panel.drag(x, y) || ShulkerTransfer.busy();
	}

	static Amount scrollAmount() {
		if (!enabled()) {
			return null;
		}
		var amount = Hotkeys.MODIFIER_MOVE_EVERYTHING.getKeybind().isKeybindHeld() ? Amount.ALL
				: Hotkeys.MODIFIER_MOVE_MATCHING.getKeybind().isKeybindHeld() ? Amount.MATCHING
				: Hotkeys.MODIFIER_MOVE_STACK.getKeybind().isKeybindHeld() ? Amount.STACK : Amount.ONE;
		var toggle = switch (amount) {
			case ALL -> Configs.Toggles.SCROLL_EVERYTHING;
			case MATCHING -> Configs.Toggles.SCROLL_MATCHING;
			case STACK -> Configs.Toggles.SCROLL_STACKS;
			case ONE, LEAVE_ONE -> Configs.Toggles.SCROLL_SINGLE;
		};
		return toggle.getBooleanValue() ? amount : null;
	}

	public static boolean scroll(double x, double y, double delta) {
		var panel = panel();
		if (panel == null || delta == 0) {
			return false;
		}
		var amount = scrollAmount();
		var slot = panel.playerSlot(x, y);
		if (amount == null || blacklisted(slot)) {
			return ShulkerTransfer.busy();
		}
		boolean reverse = (amount == Amount.ONE ? Configs.Generic.REVERSE_SCROLL_DIRECTION_SINGLE
				: Configs.Generic.REVERSE_SCROLL_DIRECTION_STACKS).getBooleanValue();
		boolean away = (delta > 0) != reverse;
		// 按位置滚动时，终端相当于箱子上方的容器，背包在下方。
		if (Configs.Generic.SLOT_POSITION_AWARE_SCROLL_DIRECTION.getBooleanValue() && slot == null) {
			away = !away;
		}
		return panel.scrollItems(x, y, away, amount) || ShulkerTransfer.busy();
	}
}
