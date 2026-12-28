package com.sdkarchive;

import com.sdkarchive.config.ClientConfig;
import fi.dy.masa.malilib.event.InitializationHandler;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

//#if MC >= 12111
import net.minecraft.resources.Identifier;
//#else
//$$ import net.minecraft.resources.ResourceLocation;
//#endif

public class SDKClient implements ModInitializer {
	public static final String MOD_NAME = "SDK Client";
	public static final String MOD_ID = "sdk-client";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// 等 MaLiLib 初始化后再注册配置和快捷键。
		InitializationHandler.getInstance().registerInitializationHandler(ClientConfig::register);
		LOGGER.info("SDK Client initialized");
	}

	// 1.21.11 起，资源标识符改名为 Identifier。
	//#if MC >= 12111
	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
	//#else
	//$$ public static ResourceLocation id(String path) {
	//$$ 	return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
	//$$ }
	//#endif
}
