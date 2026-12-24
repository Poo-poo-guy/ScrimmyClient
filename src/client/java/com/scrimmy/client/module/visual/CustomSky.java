package com.scrimmy.client.module.visual;

import com.google.gson.JsonObject;
import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.config.SettingCodec;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.render.CustomSkyRenderer;
import com.scrimmy.client.render.AuroraLayer;
import com.scrimmy.client.setting.BooleanSetting;
import com.scrimmy.client.setting.ColorSetting;
import com.scrimmy.client.setting.ModeSetting;
import com.scrimmy.client.setting.NumberSetting;
import com.scrimmy.client.setting.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;

public final class CustomSky extends Module {
    private record Palette(int planet, int bands, int rings, int glow) {}

    private static final String CUSTOM = "Custom";
    private static final Palette GOLD = new Palette(0xffbf844d, 0xffffdda1, 0xffe9ba7b, 0xffffc484);
    private static final Palette ICE = new Palette(0xff507fbe, 0xffc7f3ff, 0xff9fcef5, 0xff8adfff);
    private static final Palette CRIMSON = new Palette(0xffa43043, 0xffff9a73, 0xffdd766c, 0xffff795c);
    private static final Palette VIOLET = new Palette(0xff684299, 0xffdba8ec, 0xffac91e7, 0xffcb9aff);

    public final ModeSetting preset;
    public final ModeSetting quality;
    public final ColorSetting planet, bands, rings, glow;
    public final NumberSetting size, angle, height, tilt, motion;
    public final BooleanSetting showPlanet;
    public final AuroraLayer aurora = new AuroraLayer();
    public final BooleanSetting hideClouds;

    // Optional profile overrides, stored in CustomSky's extra config.
    public final NumberSetting lightAzimuth = new NumberSetting("lightAzimuth", "Light azimuth", -49, -180, 180, 1);
    public final NumberSetting lightElevation = new NumberSetting("lightElevation", "Light elevation", 24, -90, 90, 1);
    private final CustomSkyRenderer renderer = new CustomSkyRenderer();
    private boolean restoring;
    private boolean applyingPalette;

    public CustomSky() {
        super("CustomSky", "A procedural ringed planet, aurora curtains, stars, and horizon glow", Category.VISUAL);
        group("skyControls", "Sky", true);
        add(aurora.stars);
        add(aurora.density);
        add(aurora.brightness);
        add(aurora.meteors);
        add(aurora.frequency);
        hideClouds = add(new BooleanSetting("hideClouds", "Hide clouds", true));
        hideClouds.tooltip("Keep vanilla clouds out of the sky.");

        group("horizonControls", "Horizon", false);
        add(aurora.horizon);
        add(aurora.horizonMode);
        add(aurora.horizonColor);
        add(aurora.horizonIntensity);
        add(aurora.horizonHeight);
        add(aurora.horizonHaze);

        group("planetControls", "Planet", false);
        showPlanet = add(new BooleanSetting("showPlanet", "Planet", true));
        showPlanet.tooltip("Show the ringed planet.");
        preset = add(new ModeSetting("preset", "Preset", "Gold Giant",
                "Gold Giant", "Ice Giant", "Crimson", "Violet", CUSTOM));
        preset.tooltip("Choose a palette or edit any color to switch to Custom.");
        planet = add(new ColorSetting("planetColor", "Planet color", GOLD.planet()));
        bands = add(new ColorSetting("bandColor", "Band color", GOLD.bands()));
        rings = add(new ColorSetting("ringColor", "Ring color", GOLD.rings()));
        glow = add(new ColorSetting("glowColor", "Glow color", GOLD.glow()));
        planet.tooltip("The base color of the planet's atmosphere.");
        bands.tooltip("The secondary color of the planet's cloud bands.");
        rings.tooltip("The color and opacity of the rings.");
        glow.tooltip("The color and intensity of the atmospheric rim.");
        size = add(new NumberSetting("size", "Size", 13, 5, 23, 0.5));
        angle = add(new NumberSetting("angle", "Horizontal angle", 0, -180, 180, 1));
        height = add(new NumberSetting("height", "Height", 28, 8, 80, 1));
        tilt = add(new NumberSetting("tilt", "Ring tilt", -22, -90, 90, 1));
        size.tooltip("The planet's angular radius in degrees.");
        angle.tooltip("Compass angle in degrees. South is 0 and west is 90.");
        height.tooltip("Degrees above the horizon.");
        tilt.tooltip("Rotate the ring plane around the planet's center.");
        quality = add(new ModeSetting("quality", "Quality", "High", "Low", "High"));
        motion = add(new NumberSetting("motion", "Motion speed", 1, 0, 3, 0.05));
        quality.tooltip("Low uses fewer cloud noise layers and omits the finest ring details.");
        motion.tooltip("Set to 0 to freeze the planet at its current position.");

        group("auroraControls", "Aurora", false);
        add(aurora.enabled);
        add(aurora.preset);
        add(aurora.base);
        add(aurora.accent);
        add(aurora.intensity);
        add(aurora.coverage);
        add(aurora.speed);
        add(aurora.quality);
        add(aurora.legacyDetail);
    }

    public static CustomSky current() {
        return ScrimmyClient.MODULES.find(CustomSky.class);
    }

    public CustomSkyRenderer renderer() {
        return renderer;
    }

    public boolean shouldRender(ClientLevel level, Camera camera) {
        if (!enabled() || level == null || !Level.OVERWORLD.equals(level.dimension())
                || camera.getFluidInCamera() != FogType.NONE) return false;
        // Blindness and darkness need vanilla's sky and fog, or a glow would cut through them.
        if (camera.entity() instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS))) return false;
        if (!aurora.blockedByIris()) return true;
        renderer.close();
        return false;
    }

    @Override protected void onSettingChanged(Setting<?> setting) {
        if (setting == showPlanet && !showPlanet.get()) renderer.close();
        if (!aurora.requested()) aurora.close();
        if (restoring || applyingPalette) return;
        if (setting == preset) {
            applyPalette();
        } else if (setting == planet || setting == bands || setting == rings || setting == glow) {
            preset.set(CUSTOM);
        }
    }

    @Override public void beginRestore() {
        restoring = true;
    }

    @Override public void endRestore() {
        restoring = false;
        applyPalette();
    }

    @Override public JsonObject extraConfig() {
        JsonObject json = new JsonObject();
        SettingCodec.write(json, lightAzimuth);
        SettingCodec.write(json, lightElevation);
        return json;
    }

    @Override public void extraConfig(JsonObject json) {
        SettingCodec.read(json, lightAzimuth);
        SettingCodec.read(json, lightElevation);
    }

    private void applyPalette() {
        Palette palette = switch (preset.get()) {
            case "Gold Giant" -> GOLD;
            case "Ice Giant" -> ICE;
            case "Crimson" -> CRIMSON;
            case "Violet" -> VIOLET;
            default -> null;
        };
        if (palette == null) return;
        applyingPalette = true;
        try {
            planet.set(palette.planet());
            bands.set(palette.bands());
            rings.set(palette.rings());
            glow.set(palette.glow());
        } finally {
            applyingPalette = false;
        }
    }

    @Override public void initialize() {
        aurora.initialize(renderer);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> onDisable());
    }

    @Override protected void onDisable() {
        renderer.close();
        aurora.close();
    }
}
