package com.sdkarchive.config;

import com.google.common.collect.ImmutableList;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.sdkarchive.SDKClient;
import com.sdkarchive.bundle.BundlePanel;
import fi.dy.masa.malilib.config.ConfigManager;
import fi.dy.masa.malilib.config.ConfigUtils;
import fi.dy.masa.malilib.config.IConfigBase;
import fi.dy.masa.malilib.config.IConfigHandler;
import fi.dy.masa.malilib.config.options.ConfigBoolean;
import fi.dy.masa.malilib.config.options.ConfigBooleanHotkeyed;
import fi.dy.masa.malilib.config.options.ConfigHotkey;
import fi.dy.masa.malilib.config.options.ConfigOptionList;
import fi.dy.masa.malilib.config.options.ConfigStringList;
import fi.dy.masa.malilib.event.InputEventHandler;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.hotkeys.IHotkey;
import fi.dy.masa.malilib.hotkeys.IKeybindManager;
import fi.dy.masa.malilib.hotkeys.IKeybindProvider;
import fi.dy.masa.malilib.hotkeys.KeyCallbackToggleBooleanConfigWithMessage;
import fi.dy.masa.malilib.hotkeys.KeybindSettings;
import fi.dy.masa.malilib.registry.Registry;
import fi.dy.masa.malilib.util.GuiUtils;
import fi.dy.masa.malilib.util.data.ModInfo;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

//#if MC >= 12111
import fi.dy.masa.malilib.util.data.json.JsonUtils;
//#else
//$$ import fi.dy.masa.malilib.util.JsonUtils;
//#endif

public final class ClientConfig implements IConfigHandler, IKeybindProvider {
	private static final ConfigHotkey OPEN_CONFIG = new ConfigHotkey("openConfig", "S,C").apply("sdk-client.config");
	// 展开面板和启用功能分别绑定。
	private static final ConfigHotkey OPEN_BUNDLES = new ConfigHotkey("openBundles", "", KeybindSettings.GUI).apply("sdk-client.config");
	private static final ConfigHotkey OPEN_SHULKERS = new ConfigHotkey("openShulkers", "", KeybindSettings.GUI).apply("sdk-client.config");
	public static final ConfigBooleanHotkeyed BUNDLE_UI = new ConfigBooleanHotkeyed("bundleUI", false, "").apply("sdk-client.config");
	public static final ConfigBooleanHotkeyed SHULKER_UI = new ConfigBooleanHotkeyed("shulkerUI", false, "").apply("sdk-client.config");
	public static final ConfigBooleanHotkeyed EASY_PLACE = new ConfigBooleanHotkeyed("easyPlaceIntegration", false, "").apply("sdk-client.config");
	public static final ConfigBooleanHotkeyed MUTE_SHULKERS = new ConfigBooleanHotkeyed("disableShulkerSounds", false, "").apply("sdk-client.config");
	public static final ConfigOptionList SORT = new ConfigOptionList("terminalSort", TerminalSort.SLOT).apply("sdk-client.config");
	public static final ConfigOptionList OPEN_MODE = new ConfigOptionList("terminalOpenMode", TerminalOpenMode.CLOSED).apply("sdk-client.config");
	public static final ConfigBoolean STACK_ITEMS = new ConfigBoolean("stackTerminalItems", false).apply("sdk-client.config");
	public static final ConfigStringList BUNDLE_WHITELIST = new ConfigStringList("bundleWhitelist", ImmutableList.of()).apply("sdk-client.config");
	public static final ConfigStringList BUNDLE_BLACKLIST = new ConfigStringList("bundleBlacklist", ImmutableList.of()).apply("sdk-client.config");
	public static final ConfigStringList SHULKER_WHITELIST = new ConfigStringList("shulkerWhitelist", ImmutableList.of()).apply("sdk-client.config");
	public static final ConfigStringList SHULKER_BLACKLIST = new ConfigStringList("shulkerBlacklist", ImmutableList.of()).apply("sdk-client.config");

	// 各分类共用配置项，修改后同步生效。
	private static final List<ConfigHotkey> ACTIONS = List.of(OPEN_CONFIG, OPEN_BUNDLES, OPEN_SHULKERS);
	static final List<IConfigBase> FEATURES = List.of(BUNDLE_UI, SHULKER_UI, EASY_PLACE, SORT, OPEN_MODE, STACK_ITEMS,
			BUNDLE_WHITELIST, BUNDLE_BLACKLIST, SHULKER_WHITELIST, SHULKER_BLACKLIST);
	static final List<IConfigBase> DISABLES = List.of(MUTE_SHULKERS);
	static final List<IConfigBase> ALL = Stream.concat(Stream.concat(FEATURES.stream(), DISABLES.stream()), ACTIONS.stream()).toList();
	static final List<IHotkey> HOTKEYS = Stream.concat(ACTIONS.stream(), Stream.concat(FEATURES.stream(), DISABLES.stream()))
			.filter(IHotkey.class::isInstance).map(IHotkey.class::cast).toList();

	private static final ClientConfig INSTANCE = new ClientConfig();
	private final Path file = FabricLoader.getInstance().getConfigDir().resolve(SDKClient.MOD_ID + ".json");

	// 终端按钮与配置页使用同一份设置。
	public static void cycleSort(boolean forward) {
		SORT.setOptionListValue(SORT.getOptionListValue().cycle(forward));
		INSTANCE.save();
	}

	public static void toggleStacking() {
		STACK_ITEMS.setBooleanValue(!STACK_ITEMS.getBooleanValue());
		INSTANCE.save();
	}

	public static void register() {
		ClientConfig config = INSTANCE;
		ConfigManager.getInstance().registerConfigHandler(SDKClient.MOD_ID, config);
		InputEventHandler.getKeybindManager().registerKeybindProvider(config);
		Registry.CONFIG_SCREEN.registerConfigScreenFactory(new ModInfo(SDKClient.MOD_ID, SDKClient.MOD_NAME, ConfigScreen::new));
		BundlePanel.register();

		// 游戏内切换开关时立即保存。
		for (var feature : List.of(BUNDLE_UI, SHULKER_UI, EASY_PLACE, MUTE_SHULKERS)) {
			var toggle = new KeyCallbackToggleBooleanConfigWithMessage(feature);
			feature.getKeybind().setCallback((action, key) -> {
				boolean handled = toggle.onKeyAction(action, key);
				config.save();
				return handled;
			});
		}
		OPEN_BUNDLES.getKeybind().setCallback((action, key) -> BundlePanel.toggleOn(GuiUtils.getCurrentScreen(), false));
		OPEN_SHULKERS.getKeybind().setCallback((action, key) -> BundlePanel.toggleOn(GuiUtils.getCurrentScreen(), true));
		OPEN_CONFIG.getKeybind().setCallback((action, key) -> {
			GuiBase.openGui(new ConfigScreen());
			return true;
		});
	}

	@Override
	public void addKeysToMap(IKeybindManager manager) {
		HOTKEYS.forEach(hotkey -> manager.addKeybindToMap(hotkey.getKeybind()));
	}

	@Override
	public void addHotkeys(IKeybindManager manager) {
		manager.addHotkeysForCategory(SDKClient.MOD_NAME, "sdk-client.gui.tab.hotkeys", HOTKEYS);
	}

	@Override
	public void load() {
		if (!Files.isRegularFile(file)) {
			return;
		}

		//#if MC >= 12111
		JsonElement root = JsonUtils.parseJsonFile(file);
		//#else
		//$$ JsonElement root = JsonUtils.parseJsonFileAsPath(file);
		//#endif
		if (root != null && root.isJsonObject()) {
			ConfigUtils.readConfigBase(root.getAsJsonObject(), "Features", FEATURES);
			ConfigUtils.readConfigBase(root.getAsJsonObject(), "Disables", DISABLES);
			ConfigUtils.readHotkeys(root.getAsJsonObject(), "Hotkeys", ACTIONS);
		}
	}

	@Override
	public void save() {
		JsonObject root = new JsonObject();
		// 功能键随开关保存，独立快捷键单独保存。
		ConfigUtils.writeConfigBase(root, "Features", FEATURES);
		ConfigUtils.writeConfigBase(root, "Disables", DISABLES);
		ConfigUtils.writeHotkeys(root, "Hotkeys", ACTIONS);
		//#if MC >= 12111
		JsonUtils.writeJsonToFile(root, file);
		//#else
		//$$ JsonUtils.writeJsonToFileAsPath(root, file);
		//#endif
	}
}
