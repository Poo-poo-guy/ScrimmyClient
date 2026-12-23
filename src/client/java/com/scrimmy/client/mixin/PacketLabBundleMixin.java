package com.scrimmy.client.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.scrimmy.client.packetlab.PacketLabSession;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class PacketLabBundleMixin {
    @Inject(method = "handleBundlePacket", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/Packet;handle(Lnet/minecraft/network/PacketListener;)V"))
    private void packetLab$beforeChild(ClientboundBundlePacket bundle, CallbackInfo ci, @Local Packet<?> child) {
        PacketLabSession session = PacketLabSession.active();
        if (session != null) session.beforeHandle(child);
    }
}
