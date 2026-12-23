package com.scrimmy.client.mixin;

import com.scrimmy.client.packetlab.PacketLabSession;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.network.PacketProcessor$ListenerAndPacket")
abstract class PacketLabProcessMixin {
    @Shadow @Final private Packet<?> packet;

    @Inject(method = "handle", at = @At("HEAD"))
    private void packetLab$beforeHandle(CallbackInfo ci) {
        PacketLabSession session = PacketLabSession.active();
        if (session != null) session.beforeHandle(packet);
    }
}
