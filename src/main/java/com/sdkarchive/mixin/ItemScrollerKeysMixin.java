package com.sdkarchive.mixin;

import com.sdkarchive.bundle.ItemScrollerCompat;
import fi.dy.masa.malilib.hotkeys.IKeybind;
import fi.dy.masa.malilib.hotkeys.KeyAction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "fi.dy.masa.itemscroller.event.KeybindCallbacks", remap = false)
abstract class ItemScrollerKeysMixin {
	// MaLiLib 在鼠标回调之前就会触发转移快捷键。
	@Inject(method = "onKeyAction", at = @At("HEAD"), cancellable = true)
	private void sdkClient$dragKey(KeyAction action, IKeybind key, CallbackInfoReturnable<Boolean> result) {
		var handled = ItemScrollerCompat.onKey(action, key);
		if (handled != null) {
			result.setReturnValue(handled);
		}
	}
}
