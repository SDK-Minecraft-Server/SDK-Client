package com.sdkarchive.mixin;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public final class SDKMixinPlugin implements IMixinConfigPlugin {
	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		if (targetClassName.startsWith("fi.dy.masa.itemscroller.")) {
			return FabricLoader.getInstance().isModLoaded("itemscroller");
		}
		if (mixinClassName.endsWith(".QuickShulkerMenuMixin")) {
			return FabricLoader.getInstance().isModLoaded("quickshulker");
		}
		// 未安装投影时跳过目标类检查。
		return !targetClassName.startsWith("fi.dy.masa.litematica.") || FabricLoader.getInstance().isModLoaded("litematica");
	}

	@Override
	public void onLoad(String mixinPackage) {
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return List.of();
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
