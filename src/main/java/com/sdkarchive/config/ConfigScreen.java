package com.sdkarchive.config;

import com.sdkarchive.SDKClient;
import fi.dy.masa.malilib.gui.GuiConfigsBase;
import fi.dy.masa.malilib.gui.button.ButtonGeneric;
import fi.dy.masa.malilib.util.StringUtils;

import java.util.List;

final class ConfigScreen extends GuiConfigsBase {
	private final Tab currentTab;

	ConfigScreen() {
		this(Tab.ALL);
	}

	private ConfigScreen(Tab tab) {
		super(10, 50, SDKClient.MOD_ID, null, "sdk-client.gui.title");
		currentTab = tab;
	}

	@Override
	public void initGui() {
		super.initGui();
		// 按译文宽度排列分类按钮。
		int x = 10;
		for (Tab tab : Tab.values()) {
			ButtonGeneric button = new ButtonGeneric(x, 26, -1, 20, StringUtils.translate(tab.titleKey));
			button.setEnabled(tab != currentTab);
			addButton(button, (clicked, mouseButton) -> openTab(tab));
			x += button.getWidth() + 2;
		}
	}

	private boolean openTab(Tab tab) {
		// 切换分类时重新创建列表和搜索框。
		openGui(new ConfigScreen(tab));
		return true;
	}

	@Override
	protected boolean useKeybindSearch() {
		return currentTab == Tab.HOTKEYS;
	}

	@Override
	public List<ConfigOptionWrapper> getConfigs() {
		return switch (currentTab) {
			case ALL -> ConfigOptionWrapper.createFor(ClientConfig.ALL);
			case FEATURES -> ConfigOptionWrapper.createFor(ClientConfig.FEATURES);
			case DISABLES -> ConfigOptionWrapper.createFor(ClientConfig.DISABLES);
			case HOTKEYS -> ConfigOptionWrapper.createFor(ClientConfig.HOTKEYS);
		};
	}

	private enum Tab {
		ALL("sdk-client.gui.tab.all"),
		FEATURES("sdk-client.gui.tab.features"),
		DISABLES("sdk-client.gui.tab.disables"),
		HOTKEYS("sdk-client.gui.tab.hotkeys");

		private final String titleKey;

		Tab(String titleKey) {
			this.titleKey = titleKey;
		}
	}
}
