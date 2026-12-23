package com.scrimmy.client.mixin;

import com.scrimmy.client.module.visual.CustomSky;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.level.material.FogType;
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
        if (sky.showPlanet.get() && sky.matchFog.get() && sky.shouldRender(level, camera) && camera.getFluidInCamera() == FogType.NONE
                && sky.renderer().ready()) {
            Vector4f fog = cir.getReturnValue();
            fog.set(0, 0, 0, fog.w);
        }
    }
}
