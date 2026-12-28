package com.sdkarchive.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.sdkarchive.bundle.BundleEasyPlace;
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
@Mixin(targets = "fi.dy.masa.litematica.util.WorldUtils", remap = false)
abstract class LitematicaEasyPlaceMixin {
	@Shadow
	public static boolean handleEasyPlace(Minecraft client) {
		throw new AssertionError();
	}

	// 只在放置检查通过后补料，普通投影选取不受影响。
	@WrapOperation(method = "doEasyPlaceAction", require = 0,
			at = @At(value = "INVOKE", target = "Lfi/dy/masa/litematica/util/InventoryUtils;schematicWorldPickBlock"))
	private static void sdkClient$supplyMaterial(ItemStack required, BlockPos pos, Level world, Minecraft client,
			Operation<Void> pick, @Cancellable CallbackInfoReturnable<InteractionResult> result) {
		if (BundleEasyPlace.supply(required, () -> handleEasyPlace(client))) {
			// 等待服务端开盒时，避免投影提前报告放置失败。
			result.setReturnValue(InteractionResult.SUCCESS);
		} else {
			pick.call(required, pos, world, client);
		}
	}
}
