package com.sdkarchive.bundle;

import com.sdkarchive.bundle.BundleInventory.Bag;
import com.sdkarchive.bundle.BundleInventory.Entry;
import com.sdkarchive.bundle.StorageActions.Amount;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

// 只收集起点一侧的格子。拖回同一格不会重复转移。
final class TerminalDrag {
	private final BundleGrid grid;
	private final StorageActions actions;
	private final Amount amount;
	private final BooleanSupplier held;
	final boolean taking;
	private final BitSet visited = new BitSet();
	private final Set<Entry> entries = new LinkedHashSet<>();
	private final Map<Slot, ItemStack> slots = new LinkedHashMap<>();
	private double lastX;
	private double lastY;

	TerminalDrag(BundleGrid grid, StorageActions actions, boolean taking, double x, double y, Amount amount, BooleanSupplier held) {
		this.grid = grid;
		this.actions = actions;
		this.taking = taking;
		this.amount = amount;
		this.held = held;
		lastX = x;
		lastY = y;
	}

	boolean held() {
		return held.getAsBoolean();
	}

	// 仅在本批出现第一格时请求执行。等待开盒期间划过的格子追加到同一批。
	boolean move(double x, double y) {
		boolean empty = entries.isEmpty() && slots.isEmpty();
		// 快速划过时，补上两次鼠标事件之间经过的格子。
		double dx = x - lastX;
		double dy = y - lastY;
		int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)) / 4));
		for (int i = 1; i <= steps; i++) {
			visit(lastX + dx * i / steps, lastY + dy * i / steps);
		}
		lastX = x;
		lastY = y;
		return empty && (!entries.isEmpty() || !slots.isEmpty());
	}

	private void visit(double x, double y) {
		if (taking) {
			int index = grid.indexAt(x, y);
			var entry = grid.entry(index);
			if (entry != null && entry.canTake() && !visited.get(index)) {
				visited.set(index);
				if (amount == Amount.MATCHING) {
					entries.addAll(grid.matching(entry.stack()));
				} else {
					entries.add(entry);
				}
				grid.markPressed(index);
			}
		} else {
			var slot = grid.panel.playerSlot(x, y);
			if (actions.canStore(slot) && !ShulkerTransfer.isBuffer(slot) && !visited.get(slot.getContainerSlot())) {
				visited.set(slot.getContainerSlot());
				if (amount == Amount.MATCHING) {
					for (var match : actions.matchingSlots(slot.getItem())) {
						visited.set(match.getContainerSlot());
						slots.putIfAbsent(match, match.getItem().copy());
					}
				} else {
					slots.put(slot, slot.getItem().copy());
				}
			}
		}
	}

	void transfer(Bag selected) {
		if (taking) {
			var current = new ArrayList<Entry>();
			for (var entry : entries) {
				var source = grid.resolve(entry);
				if (source != null && source.canTake() && ItemStack.matches(source.stack(), entry.stack())) {
					current.add(source);
				}
			}
			entries.clear();
			if (!current.isEmpty()) {
				actions.quickTake(current, amount, null);
			}
		} else {
			var current = slots.entrySet().stream()
					.filter(e -> actions.canStore(e.getKey()) && ItemStack.matches(e.getKey().getItem(), e.getValue()))
					.map(Map.Entry::getKey).toList();
			slots.clear();
			if (!current.isEmpty()) {
				actions.storeSlots(selected, current, amount);
			}
		}
	}
}
