package com.scrimmy.client.module.visual.reflections;

import com.mojang.logging.LogUtils;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.setting.BooleanSetting;
import com.scrimmy.client.setting.ModeSetting;
import com.scrimmy.client.setting.NumberSetting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import org.joml.Matrix4fc;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

public final class Reflections extends Module {
    private static final Logger LOG = LogUtils.getLogger();
    private static Reflections active;

    private static final double DROP_SECONDS = 1.8;

    final NumberSetting strength, darkness, puddles, blur, reach;
    final BooleanSetting ripples;
    final ModeSetting quality;

    // Ripples left by the player's steps and landings: x, y, z, and start time in seconds.
    private final double[][] drops = new double[4][4];
    private int nextDrop;
    private boolean wasOnGround;

    private ReflectionRenderer renderer;
    private MethodHandle shaderPackActive;

    public Reflections() {
        super("Reflections", "Turn the ground into a glossy wet mirror", Category.VISUAL);
        strength = percent("strength", "Strength (%)", 90);
        reach = add(new NumberSetting("reach", "Max distance (blocks)", 192, 32, 256, 8));
        quality = add(new ModeSetting("quality", "Quality", "Medium", "Low", "Medium", "High", "Ultra"));
        strength.tooltip("Set how strongly the ground mirrors the world and sky.");
        reach.tooltip("Set how far from the camera the effect can reach.");
        quality.tooltip("Adjust reflection resolution, ray steps, and blur samples.");

        group("surface", "Surface finish", true);
        settings().getLast().tooltip("Adjust the look of the wet surface.");
        darkness = percent("darkness", "Darkness (%)", 50);
        blur = percent("blur", "Blur (%)", 45);
        puddles = percent("puddles", "Puddles (%)", 30);
        ripples = add(new BooleanSetting("ripples", "Ripples", true));
        darkness.tooltip("Darken the ground under the reflection. Lower values show more texture.");
        blur.tooltip("Stretch and soften the reflection.");
        puddles.tooltip("Break the wet coat into glossy and dull patches. Zero is an even mirror.");
        ripples.tooltip("Rain drop rings, plus rings where you step and land.");
    }

    private NumberSetting percent(String key, String label, int value) {
        return add(new NumberSetting(key, label, value, 0, 100, 1));
    }

    @Override public void initialize() {
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloader(
                Identifier.fromNamespaceAndPath("scrimmyclient", "reflections"),
                (ResourceManagerReloadListener) manager -> release());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> release());
    }

    @Override protected void onEnable() {
        if (FabricLoader.getInstance().isModLoaded("iris")) {
            try {
                var api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                var lookup = MethodHandles.publicLookup();
                Object instance = lookup.findStatic(api, "getInstance", MethodType.methodType(api)).invoke();
                shaderPackActive = lookup.findVirtual(api, "isShaderPackInUse", MethodType.methodType(boolean.class))
                        .bindTo(instance);
            } catch (Throwable error) {
                fail("Could not check the Iris shader pack status.", error);
                return;
            }
        }
        active = this;
    }

    @Override protected void onDisable() {
        active = null;
        shaderPackActive = null;
        release();
    }

    public static void afterWorld(GameRenderer gameRenderer, Matrix4fc projection, Matrix4fc view, float partialTick) {
        Reflections module = active;
        if (module != null) module.render(gameRenderer, projection, view, partialTick);
    }

    private void render(GameRenderer gameRenderer, Matrix4fc projection, Matrix4fc view, float partialTick) {
        if (shaderPackActive != null) {
            try {
                if ((boolean) shaderPackActive.invokeExact()) {
                    fail("Disabled while an Iris shader pack is active.", null);
                    return;
                }
            } catch (Throwable error) {
                fail("Could not check the Iris shader pack status.", error);
                return;
            }
        }
        if (strength.get() == 0 || gameRenderer.isPanoramicMode()) return;
        try {
            if (renderer == null) renderer = new ReflectionRenderer();
            trackSteps(gameRenderer, partialTick);
            renderer.draw(this, gameRenderer, projection, view, partialTick);
        } catch (RuntimeException | LinkageError error) {
            fail("The reflection pipeline is unavailable.", error);
        }
    }

    private void trackSteps(GameRenderer gameRenderer, float partialTick) {
        var player = gameRenderer.getMinecraft().player;
        if (player == null) return;
        boolean onGround = player.onGround() && !player.isSpectator();
        if (onGround) {
            var pos = player.getPosition(partialTick);
            double[] last = drops[(nextDrop + drops.length - 1) % drops.length];
            if (!wasOnGround || Math.hypot(pos.x - last[0], pos.z - last[2]) > 1.8) {
                drops[nextDrop] = new double[] {pos.x, pos.y, pos.z, System.nanoTime() * 1.0e-9};
                nextDrop = (nextDrop + 1) % drops.length;
            }
        }
        wasOnGround = onGround;
    }

    /** Age in seconds of a step ripple, or -1 when the slot has nothing to draw. */
    float dropAge(int slot) {
        if (drops[slot][3] == 0) return -1f;
        double age = System.nanoTime() * 1.0e-9 - drops[slot][3];
        return age < DROP_SECONDS ? (float) age : -1f;
    }

    double[] drop(int slot) {
        return drops[slot];
    }

    private void fail(String message, Throwable error) {
        LOG.warn("Reflections: " + message, error);
        enabled(false);
    }

    private void release() {
        if (renderer == null) return;
        renderer.close();
        renderer = null;
    }
}
