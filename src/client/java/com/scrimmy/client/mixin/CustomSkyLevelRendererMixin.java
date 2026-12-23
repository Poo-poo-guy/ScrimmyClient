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

    @Inject(method = "addSkyPass", at = @At("HEAD"), cancellable = true)
    private void scrimmy$replaceSky(FrameGraphBuilder graph, Camera camera, GpuBufferSlice fog, CallbackInfo ci) {
        CustomSky sky = CustomSky.current();
        if (!sky.shouldRender(level, camera) || !sky.renderer().ready()) return;

        var pass = graph.addPass("custom sky");
        var target = pass.readsAndWrites(targets.main);
        targets.main = target;
        pass.executes(() -> sky.renderer().draw(target.get(), camera, sky));
        ci.cancel();
    }

    @Inject(method = "addCloudsPass", at = @At("HEAD"), cancellable = true)
    private void scrimmy$hideClouds(CallbackInfo ci) {
        CustomSky sky = CustomSky.current();
        if (sky.hideClouds.get() && sky.shouldRender(level, minecraft.gameRenderer.getMainCamera())
                && sky.renderer().ready()) ci.cancel();
    }
}
