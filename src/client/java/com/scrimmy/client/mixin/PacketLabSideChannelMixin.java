package com.scrimmy.client.mixin;

import com.scrimmy.client.packetlab.SideChannelScanner;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
abstract class PacketLabSideChannelMixin {
    // Observe both decoded network packets and in-memory integrated-server packets.
    @Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V",
            at = @At("HEAD"))
    private void packetLab$observeIncoming(ChannelHandlerContext context, Packet<?> packet, CallbackInfo ci) {
        SideChannelScanner.receive((Connection) (Object) this, packet);
    }
}
