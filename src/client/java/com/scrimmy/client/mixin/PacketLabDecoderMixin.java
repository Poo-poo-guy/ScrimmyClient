package com.scrimmy.client.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.scrimmy.client.packetlab.PacketLabSession;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.PacketDecoder;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(PacketDecoder.class)
abstract class PacketLabDecoderMixin {
    // Vanilla already measured the uncompressed frame. Observe it before Netty groups bundles.
    @Inject(method = "decode", at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
    private void packetLab$decoded(ChannelHandlerContext context, ByteBuf input, List<Object> output, CallbackInfo ci,
                                   @Local(ordinal = 0) int bytes, @Local Packet<?> packet) {
        PacketLabSession session = PacketLabSession.active();
        if (session != null) session.receive(context.channel(), packet, bytes);
    }
}
