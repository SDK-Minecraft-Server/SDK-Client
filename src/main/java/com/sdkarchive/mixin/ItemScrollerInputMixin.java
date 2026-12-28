package com.sdkarchive.mixin;

import com.sdkarchive.bundle.ItemScrollerCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "fi.dy.masa.itemscroller.event.InputHandler", remap = false)
abstract class ItemScrollerInputMixin {
	@Inject(method = "onMouseScroll", at = @At("HEAD"), cancellable = true)
	//#if MC >= 12109
	private void sdkClient$scroll(double x, double y, double amount, CallbackInfoReturnable<Boolean> result) {
	//#else
	//$$ private void sdkClient$scroll(int x, int y, double amount, CallbackInfoReturnable<Boolean> result) {
	//#endif
		if (ItemScrollerCompat.scroll(x, y, amount)) {
			result.setReturnValue(true);
		}
	}

	// 返回 false 让 Fabric 继续分发给终端，避免 Shift 点击被判为在背包外丢弃。
	@Inject(method = "onMouseClick", at = @At("HEAD"), cancellable = true)
	private void sdkClient$click(CallbackInfoReturnable<Boolean> result) {
		if (ItemScrollerCompat.ownsClick()) {
			result.setReturnValue(false);
		}
	}

	@Inject(method = "onMouseMove", at = @At("HEAD"), cancellable = true)
	//#if MC >= 12109
	private void sdkClient$drag(double x, double y, CallbackInfo ci) {
	//#else
	//$$ private void sdkClient$drag(int x, int y, CallbackInfo ci) {
	//#endif
		if (ItemScrollerCompat.drag(x, y)) {
			ci.cancel();
		}
	}
}
