package com.sdkarchive.bundle;

import com.sdkarchive.bundle.BundleInventory.Entry;
import com.sdkarchive.config.ClientConfig;
import com.sdkarchive.config.TerminalSort;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

//#if MC >= 260100
import net.minecraft.client.gui.GuiGraphicsExtractor;
//#else
//$$ import net.minecraft.client.gui.GuiGraphics;
//#endif

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;

final class BundleGrid extends AbstractWidget {
	private static final int ROWS = 5;
	private static final int CELL = 18;
	private static final int GRID_TOP = 48;
	final BundlePanel panel;
	private final AbstractContainerScreen<?> screen;
	private final int columns;
	private final BitSet pressed = new BitSet();
	private List<Entry> sources = List.of();
	private List<TerminalCell> results = List.of();
	private List<TerminalCell> afterDrag;
	int page;
	boolean insertFailed;

	BundleGrid(BundlePanel panel, AbstractContainerScreen<?> screen, int x, int y, int columns) {
		super(x, y, columns * CELL + 14, 166, BundlePanel.text("toggle"));
		this.panel = panel;
		this.screen = screen;
		this.columns = columns;
		// 网格只负责绘制，输入由面板统一处理。
		active = false;
	}

	void setResults(List<Entry> entries, boolean reset) {
		pressed.clear();
		sources = entries;
		String language = Minecraft.getInstance().getLanguageManager().getSelected();
		boolean stacked = ClientConfig.STACK_ITEMS.getBooleanValue();
		var updated = TerminalCell.arrange(entries, (TerminalSort) ClientConfig.SORT.getOptionListValue(),
				stacked, Locale.forLanguageTag(language.replace('_', '-')));
		if (panel.taking()) {
			// 拖出时只更新本页各格的数量，已取空的格子留空，松键后再补位。
			afterDrag = updated;
			int start = page * columns * ROWS;
			for (int i = start; i < Math.min(start + columns * ROWS, results.size()); i++) {
				var cell = results.get(i);
				if (cell != null) {
					var source = cell.entry();
					boolean merged = stacked && source.stack().isStackable();
					results.set(i, updated.stream().filter(next -> (merged || sameSlot(next.entry(), source))
							&& ItemStack.isSameItemSameComponents(next.entry().stack(), source.stack())).findFirst().orElse(null));
				}
			}
		} else {
			results = updated;
		}
		insertFailed = false;
		if (reset) {
			page = 0;
		}
	}

	int pages() {
		// 空袋也保留一页，方便存入物品。
		return Math.max(1, Math.ceilDiv(results.size(), columns * ROWS));
	}

	int cellOnPage(int index) {
		return index % (columns * ROWS);
	}

	boolean contains(double x, double y) {
		// 包含面板上方的排序栏，防止持物点击时被原版判定为丢弃。
		return x >= getX() && x < getX() + getWidth() && y >= getY() - 22 && y < getY() + getHeight();
	}

	int indexAt(double x, double y) {
		// 将当前页的鼠标位置换算为搜索结果索引。
		double dx = x - getX() - 7;
		double dy = y - getY() - GRID_TOP;
		if (dx < 0 || dx >= columns * CELL || dy < 0 || dy >= ROWS * CELL) {
			return -1;
		}
		return (page * ROWS + (int) dy / CELL) * columns + (int) dx / CELL;
	}

	Entry entry(int index) {
		var cell = index >= 0 && index < results.size() ? results.get(index) : null;
		return cell == null ? null : cell.entry();
	}

	void markPressed(int index) {
		if (ShulkerTransfer.waiting(screen) || panel.taking()) {
			pressed.set(index);
		}
	}

	void clearPressed() {
		pressed.clear();
	}

	void endDrag() {
		clearPressed();
		if (afterDrag != null) {
			results = afterDrag;
			afterDrag = null;
		}
	}

	// 潜影盒有固定格子，收纳袋取出后剩余物品会前移。
	private static boolean sameSlot(Entry current, Entry source) {
		return current.bag().slot() == source.bag().slot()
				&& (source.bag().box() == null || current.index() == source.index());
	}

	Entry resolve(Entry source) {
		for (var entry : sources) {
			if (sameSlot(entry, source) && ItemStack.isSameItemSameComponents(entry.stack(), source.stack())) {
				return entry;
			}
		}
		return null;
	}

	// 取出范围跨页，仍受当前容器与搜索条件限制。
	List<Entry> matching(ItemStack stack) {
		if (stack == null) {
			// 全部转移按原顺序逐组检查，旧版取走袋口一组后下一组才变为可取。
			return sources;
		}
		return sources.stream().filter(Entry::canTake)
				.filter(entry -> ItemStack.isSameItemSameComponents(entry.stack(), stack)).toList();
	}

	@Override
	//#if MC >= 260400
	protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
		int mouseX = graphics.mouseX();
		int mouseY = graphics.mouseY();
	//#elseif MC >= 260100
	//$$ protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
	//#else
	//$$ protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
	//#endif
		Minecraft client = Minecraft.getInstance();
		int left = getX();
		int top = getY();
		int right = left + getWidth();
		int bottom = top + getHeight();
		graphics.fill(left + 1, top, right - 1, bottom, 0xFF000000);
		graphics.fill(left, top + 1, right, bottom - 1, 0xFF000000);
		graphics.fill(left + 1, top + 1, right - 1, bottom - 1, 0xFF555555);
		graphics.fill(left + 1, top + 1, right - 3, bottom - 3, 0xFFFFFFFF);
		graphics.fill(left + 3, top + 3, right - 3, bottom - 3, 0xFFC6C6C6);

		int hovered = indexAt(mouseX, mouseY);
		boolean carrying = !screen.getMenu().getCarried().isEmpty();
		for (int i = 0; i < columns * ROWS; i++) {
			int x = left + 7 + i % columns * CELL;
			int y = top + GRID_TOP + i / columns * CELL;
			int index = page * columns * ROWS + i;
			Entry entry = entry(index);
			graphics.fill(x, y, x + CELL, y + CELL, 0xFFFFFFFF);
			graphics.fill(x, y, x + 17, y + 17, 0xFF373737);
			graphics.fill(x + 1, y + 1, x + 17, y + 17, 0xFF8B8B8B);
			if (entry != null) {
				int count = results.get(index).count();
				String amount = count > 99 ? "" : count > 1 ? Integer.toString(count) : null;
				//#if MC >= 260100
				graphics.item(entry.stack(), x + 1, y + 1);
				graphics.itemDecorations(client.font, entry.stack(), x + 1, y + 1, amount);
				//#else
				//$$ graphics.renderItem(entry.stack(), x + 1, y + 1);
				//$$ graphics.renderItemDecorations(client.font, entry.stack(), x + 1, y + 1, amount);
				//#endif
				if (count > 99) {
					drawLabel(graphics, Component.literal(Integer.toString(count)), x + 17, y + 17, 16, true);
				}
			}
			// 拿着物品时，暗色格也可用于存入。
			boolean locked = entry != null && !entry.canTake() && !carrying;
			if (locked || pressed.get(index) || index == hovered) {
				int color = locked ? 0x80000000 : pressed.get(index) ? 0x70FFCC55 : 0x80FFFFFF;
				//#if MC >= 12106
				graphics.fill(x + 1, y + 1, x + 17, y + 17, color);
				//#else
				//$$ graphics.fill(x + 1, y + 1, x + 17, y + 17, 200, color);
				//#endif
			}
		}

		// 短操作只标记格子，等待较久时再显示同步提示。
		var label = Component.literal((page + 1) + "/" + pages());
		if (ShulkerTransfer.slow()) {
			label.append(" ").append(BundlePanel.text("waiting"));
		}
		drawLabel(graphics, label, left + getWidth() / 2, top + 151, getWidth() - 44, false);
		Entry entry = entry(hovered);
		if (entry != null && (!carrying || insertFailed)) {
			List<Component> tooltip = new ArrayList<>();
			if (carrying) {
				tooltip.add(BundlePanel.text("cannot_insert"));
			} else {
				// 在原版提示下方追加来源和取出限制。
				tooltip.addAll(Screen.getTooltipFromItem(client, entry.stack()));
				var cell = results.get(hovered);
				if (cell.count() != entry.stack().getCount()) {
					tooltip.add(BundlePanel.text("total", cell.count(), entry.stack().getCount()).withStyle(ChatFormatting.AQUA));
					if (cell.available() < cell.count()) {
						tooltip.add(BundlePanel.text("available", cell.available()).withStyle(ChatFormatting.YELLOW));
					}
				}
				var bag = entry.bag();
				tooltip.add(BundlePanel.text("source", bag.number(), bag.slot().getItem().getHoverName()).withStyle(ChatFormatting.GRAY));
				if (!entry.canTake()) {
					tooltip.add(BundlePanel.text("top_only").withStyle(ChatFormatting.YELLOW));
				}
			}
			//#if MC >= 12106
			graphics.setComponentTooltipForNextFrame(client.font, tooltip, mouseX, mouseY);
			//#else
			//$$ graphics.renderComponentTooltip(client.font, tooltip, mouseX, mouseY);
			//#endif
		}
	}

	// 大数量贴右下角，页码居中，按可用宽度缩放。
	//#if MC >= 260100
	private void drawLabel(GuiGraphicsExtractor graphics, Component label, int x, int y, int width, boolean count) {
	//#else
	//$$ private void drawLabel(GuiGraphics graphics, Component label, int x, int y, int width, boolean count) {
	//#endif
		var font = Minecraft.getInstance().font;
		int size = font.width(label);
		float scale = Math.min(1.0F, (float) width / size);
		//#if MC >= 12106
		graphics.pose().pushMatrix();
		graphics.pose().translate(x, y);
		graphics.pose().scale(scale, scale);
		//#else
		//$$ graphics.pose().pushPose();
		//$$ graphics.pose().translate(x, y, count ? 200 : 0);
		//$$ graphics.pose().scale(scale, scale, 1);
		//#endif
		int color = count ? 0xFFFFFFFF : 0xFF404040;
		//#if MC >= 260100
		graphics.text(font, label, count ? -size : -size / 2, count ? -8 : -4, color, count);
		//#else
		//$$ graphics.drawString(font, label, count ? -size : -size / 2, count ? -8 : -4, color, count);
		//#endif
		//#if MC >= 12106
		graphics.pose().popMatrix();
		//#else
		//$$ graphics.pose().popPose();
		//#endif
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}
