package com.scrimmy.client.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.scrimmy.client.module.visual.CustomSky;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LevelTargetBundle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class CustomSkyLevelRendererMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private LevelTargetBundle targets;
    @Shadow private ClientLevel level;

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void scrimmy$clearSkyFrame(CallbackInfo ci) {
        CustomSky.current().aurora.beginFrame();
    }

    @Inject(method = "addSkyPass", at = @At("HEAD"), cancellable = true)
    private void scrimmy$replaceSky(FrameGraphBuilder graph, Camera camera, GpuBufferSlice fog, CallbackInfo ci) {
        CustomSky sky = CustomSky.current();
        if (!sky.shouldRender(level, camera)) return;

        // Vanilla's clear pass already uses the black fog color.
        var main = sky.aurora.schedule(graph, targets.main, camera, sky);
        targets.main = main;
        ci.cancel();
    }

    @Inject(method = "addCloudsPass", at = @At("HEAD"), cancellable = true)
    private void scrimmy$hideClouds(CallbackInfo ci) {
        CustomSky sky = CustomSky.current();
        if (sky.hideClouds.get() && sky.shouldRender(level, minecraft.gameRenderer.getMainCamera())) ci.cancel();
    }
}
