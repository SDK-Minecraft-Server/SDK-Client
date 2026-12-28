package com.sdkarchive.bundle;

import net.minecraft.client.gui.components.Button;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

//#if MC >= 260100
import net.minecraft.client.gui.GuiGraphicsExtractor;
//#else
//$$ import net.minecraft.client.gui.GuiGraphics;
//#endif
//#if MC < 12111
//$$ import net.minecraft.client.gui.Font;
//#endif

final class BundleButton extends Button {
	private final ItemStack icon;

	BundleButton(int x, int y, boolean shulkers, OnPress onPress) {
		super(x, y, 20, 20, BundlePanel.text("toggle"), onPress, DEFAULT_NARRATION);
		icon = (shulkers ? Items.SHULKER_BOX : Items.BUNDLE).getDefaultInstance();
	}

	// 沿用原版按钮背景和朗读文本，图标跟随资源包。
	@Override
	//#if MC >= 260400
	protected void extractContents(GuiGraphicsExtractor graphics) {
	//#elseif MC >= 260100
	//$$ protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
	//#elseif MC >= 12111
	//$$ protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		//$$ renderDefaultSprite(graphics);
	//#else
	//$$ public void renderString(GuiGraphics graphics, Font font, int color) {
	//#endif
		//#if MC >= 260100
		extractDefaultSprite(graphics);
		graphics.item(icon, getX() + 2, getY() + 2);
		//#else
		//$$ graphics.renderItem(icon, getX() + 2, getY() + 2);
		//#endif
	}
}
