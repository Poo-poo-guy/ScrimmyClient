package com.scrimmy.client.mixin;

import com.scrimmy.client.packetlab.PacketLabSession;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.PacketEncoder;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PacketEncoder.class)
abstract class PacketLabEncoderMixin {
    // The finished frame holds exactly one encoded packet. Only its type and size are observed, never its contents.
    @Inject(method = "encode(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;Lio/netty/buffer/ByteBuf;)V",
            at = @At("TAIL"))
    private void packetLab$encoded(ChannelHandlerContext context, Packet<?> packet, ByteBuf output, CallbackInfo ci) {
        PacketLabSession session = PacketLabSession.active();
        if (session != null) session.send(context.channel(), packet, output.readableBytes());
    }
}
