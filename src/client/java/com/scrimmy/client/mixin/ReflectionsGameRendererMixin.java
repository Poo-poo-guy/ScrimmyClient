package com.scrimmy.client.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.scrimmy.client.module.visual.reflections.Reflections;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class ReflectionsGameRendererMixin {
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target =
            "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;"
                    + "Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lorg/joml/Matrix4f;"
                    + "Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"
                    + "Lorg/joml/Vector4f;Z)V"))
    private void scrimmy$reflectWorld(DeltaTracker delta, CallbackInfo ci,
                                      @Local(ordinal = 0) Matrix4f projection, @Local(ordinal = 1) Matrix4f view) {
        Reflections.afterWorld((GameRenderer) (Object) this, projection, view, delta.getGameTimeDeltaPartialTick(true));
    }
}
