package com.sdkarchive.bundle;

import com.sdkarchive.bundle.BundleInventory.Entry;
import com.sdkarchive.config.TerminalSort;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

// 汇总数量只用于显示，点击仍指向一个真实槽位。
record TerminalCell(Entry entry, int count, int available) {
	private TerminalCell(Entry entry) {
		this(entry, entry.stack().getCount(), entry.canTake() ? entry.stack().getCount() : 0);
	}

	private TerminalCell merge(Entry other) {
		int amount = other.stack().getCount();
		// 旧版收纳袋优先选能直接取出的袋口物品。
		Entry source = !entry.canTake() && other.canTake() ? other : entry;
		return new TerminalCell(source, count + amount, available + (other.canTake() ? amount : 0));
	}

	static List<TerminalCell> arrange(List<Entry> entries, TerminalSort sort, boolean stack, Locale locale) {
		var cells = new ArrayList<TerminalCell>(entries.size());
		var positions = new HashMap<ItemKey, Integer>();
		for (var entry : entries) {
			if (stack && entry.stack().isStackable()) {
				Integer index = positions.putIfAbsent(new ItemKey(entry.stack()), cells.size());
				if (index != null) {
					cells.set(index, cells.get(index).merge(entry));
					continue;
				}
			}
			cells.add(new TerminalCell(entry));
		}
		// 稳定排序，相同数量或名称保留原槽位顺序。
		switch (sort) {
			case SLOT -> {}
			case COUNT_DESC -> cells.sort(Comparator.comparingInt(TerminalCell::count).reversed());
			case COUNT_ASC -> cells.sort(Comparator.comparingInt(TerminalCell::count));
			case NAME_ASC, NAME_DESC -> {
				var byName = Comparator.comparing((TerminalCell cell) -> cell.entry.stack().getHoverName().getString(),
						Collator.getInstance(locale));
				cells.sort(sort == TerminalSort.NAME_ASC ? byName : byName.reversed());
			}
			case ID -> cells.sort(Comparator.comparing(cell -> BuiltInRegistries.ITEM.getKey(cell.entry.stack().getItem()).toString()));
		}
		return cells;
	}

	// 原版判定包含自定义名称、耐久、附魔等组件，忽略数量。
	private record ItemKey(ItemStack stack) {
		@Override
		public boolean equals(Object obj) {
			return obj instanceof ItemKey other && ItemStack.isSameItemSameComponents(stack, other.stack);
		}

		@Override
		public int hashCode() {
			return ItemStack.hashItemAndComponents(stack);
		}
	}
}
