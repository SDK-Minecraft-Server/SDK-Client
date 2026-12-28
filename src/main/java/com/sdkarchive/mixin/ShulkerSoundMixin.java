package com.sdkarchive.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.sdkarchive.config.ClientConfig;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.sounds.SoundEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SoundEngine.class)
abstract class ShulkerSoundMixin {
	// 原版和 QuickShulker 共用开关盒音效，保留其他声音的播放条件。
	@ModifyExpressionValue(method = "play", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/resources/sounds/SoundInstance;canPlaySound()Z"))
	private boolean sdkClient$allowSound(boolean allowed, SoundInstance sound) {
		if (!allowed || !ClientConfig.MUTE_SHULKERS.getBooleanValue()) {
			return allowed;
		}
		//#if MC >= 12111
		var id = sound.getIdentifier();
		//#else
		//$$ var id = sound.getLocation();
		//#endif
		//#if MC >= 12102
		return !id.equals(SoundEvents.SHULKER_BOX_OPEN.location()) && !id.equals(SoundEvents.SHULKER_BOX_CLOSE.location());
		//#else
		//$$ return !id.equals(SoundEvents.SHULKER_BOX_OPEN.getLocation()) && !id.equals(SoundEvents.SHULKER_BOX_CLOSE.getLocation());
		//#endif
	}
}
