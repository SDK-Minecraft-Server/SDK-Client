package com.sdkarchive.mixin;

import com.sdkarchive.bundle.ShulkerTransfer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class QuickShulkerMenuMixin {
	// 等原版将网络事件转到客户端主线程。
	@Inject(method = "handleOpenScreen", at = @At("HEAD"), cancellable = true)
	private void sdkClient$openShulker(ClientboundOpenScreenPacket packet, CallbackInfo callback) {
		if (Minecraft.getInstance().isSameThread() && ShulkerTransfer.open(packet)) {
			callback.cancel();
		}
	}

	// 原版写好完整菜单或单个槽位后立即检查，省去等待下一刻的时间。
	@Inject(method = {"handleContainerContent", "handleContainerSetSlot"}, at = @At("TAIL"))
	private void sdkClient$syncShulker(CallbackInfo callback) {
		ShulkerTransfer.synced();
	}
}
