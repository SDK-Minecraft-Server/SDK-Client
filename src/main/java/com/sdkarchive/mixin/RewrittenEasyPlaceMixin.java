package com.sdkarchive.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.sdkarchive.bundle.BundleEasyPlace;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.tool.ToolMode;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "fi.dy.masa.litematica.util.EasyPlaceUtils", remap = false)
abstract class RewrittenEasyPlaceMixin {
	@Shadow
	public static boolean handleEasyPlaceWithMessage() {
		throw new AssertionError();
	}

	// 开盒前已经按过激活键，回包时允许玩家松键。
	private static void sdkClient$resume() {
		//#if MC >= 12109
		if (!Configs.Generic.EASY_PLACE_POST_REWRITE.getBooleanValue()) {
			return;
		}
		//#endif
		if (Configs.Generic.EASY_PLACE_MODE.getBooleanValue() && DataManager.getToolMode() != ToolMode.REBUILD) {
			handleEasyPlaceWithMessage();
		}
	}

	@WrapOperation(method = "handleEasyPlace", require = 0,
			at = @At(value = "INVOKE", target = "Lfi/dy/masa/litematica/util/InventoryUtils;schematicWorldPickBlock"))
	private static void sdkClient$supplyMaterial(ItemStack required, BlockPos pos, Level world, Minecraft client,
			Operation<Void> pick, @Cancellable CallbackInfoReturnable<InteractionResult> result) {
		if (BundleEasyPlace.supply(required, RewrittenEasyPlaceMixin::sdkClient$resume)) {
			result.setReturnValue(InteractionResult.SUCCESS);
		} else {
			pick.call(required, pos, world, client);
		}
	}
}
