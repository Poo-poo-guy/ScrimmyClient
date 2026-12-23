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

    final NumberSetting intensity, wetness, roughness, fresnel, distance;
    final BooleanSetting sides, ripples, skyTint;
    final ModeSetting quality;

    private ReflectionRenderer renderer;
    private MethodHandle shaderPackActive;

    public Reflections() {
        super("Reflections", "Add wet-surface reflections to the world", Category.VISUAL);
        intensity = percent("intensity", "Intensity (%)", 65);
        wetness = percent("wetness", "Wetness (%)", 67);
        distance = add(new NumberSetting("maxDistance", "Max distance (blocks)", 36, 8, 72, 1));
        quality = add(new ModeSetting("quality", "Quality", "Medium", "Low", "Medium", "High", "Ultra"));
        intensity.tooltip("Set the strength of the reflected layer.");
        wetness.tooltip("Set how much of the surface is covered by puddles.");
        distance.tooltip("Set how far from the camera the effect can reach.");
        quality.tooltip("Adjust reflection resolution, ray steps, and blur samples.");

        group("surface", "Surface finish", false);
        settings().getLast().tooltip("Adjust the look of the wet surface.");
        roughness = percent("roughness", "Roughness (%)", 35);
        fresnel = percent("fresnel", "Fresnel strength (%)", 85);
        sides = add(new BooleanSetting("sideFaces", "Side face reflections", false));
        ripples = add(new BooleanSetting("ripples", "Ripples", true));
        skyTint = add(new BooleanSetting("skyTint", "Tint from sky color", true));
        roughness.tooltip("Soften reflections of objects farther from the puddle.");
        fresnel.tooltip("Make reflections stronger when viewed at a shallow angle.");
        sides.tooltip("Add a faint reflection to vertical faces.");
        ripples.tooltip("Add gentle ripples that strengthen in rain.");
        skyTint.tooltip("Blend the local sky hue into the reflection.");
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
        if (intensity.get() == 0 || wetness.get() == 0 || gameRenderer.isPanoramicMode()) return;
        try {
            if (renderer == null) renderer = new ReflectionRenderer();
            renderer.draw(this, gameRenderer, projection, view, partialTick);
        } catch (RuntimeException | LinkageError error) {
            fail("The reflection pipeline is unavailable.", error);
        }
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
