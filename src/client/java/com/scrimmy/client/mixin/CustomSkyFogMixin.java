package com.scrimmy.client.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.scrimmy.client.module.visual.CustomSky;
import com.scrimmy.client.render.HorizonHaze;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FogRenderer.class)
abstract class CustomSkyFogMixin {
    @Inject(method = "computeFogColor", at = @At("RETURN"))
    private void scrimmy$matchSkyFog(Camera camera, float partialTick, ClientLevel level, int renderDistance,
                                     float darkenWorld, CallbackInfoReturnable<Vector4f> cir) {
        CustomSky sky = CustomSky.current();
        if (sky.shouldRender(level, camera)) {
            Vector4f fog = cir.getReturnValue();
            if (sky.aurora.horizonActive()) {
                float[] rgb = sky.aurora.horizonRgb();
                fog.set(rgb[0], rgb[1], rgb[2], fog.w);
            } else {
                fog.set(0, 0, 0, fog.w);
            }
        }
    }

    // Hook before the buffer is mapped: by the updateBuffer call the FogData fields have already been read.
    @Inject(method = "setupFog", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;getDevice()Lcom/mojang/blaze3d/systems/GpuDevice;"))
    private void scrimmy$hazeTerrain(Camera camera, int renderDistance, DeltaTracker delta, float darkenWorld,
                                     ClientLevel level, CallbackInfoReturnable<Vector4f> cir, @Local FogData data) {
        CustomSky sky = CustomSky.current();
        float amount = sky.aurora.horizonHaze.get().floatValue() * 0.01f;
        if (amount <= 0 || !sky.aurora.horizonActive() || !sky.shouldRender(level, camera)) return;
        HorizonHaze haze = HorizonHaze.of(data.renderDistanceEnd, amount);
        // Never thin out fog that is already heavier, such as during rain.
        if (haze.end() >= data.environmentalEnd) return;
        data.environmentalStart = haze.start();
        data.environmentalEnd = haze.end();
    }
}
