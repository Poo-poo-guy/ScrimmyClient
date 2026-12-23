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
    private record Palette(int planet, int bands, int rings, int glow, int stars) {}

    private static final String CUSTOM = "Custom";
    private static final Palette GOLD = new Palette(0xffbf844d, 0xffffdda1, 0xffe9ba7b, 0xffffc484, 0xffd5e0ff);
    private static final Palette ICE = new Palette(0xff507fbe, 0xffc7f3ff, 0xff9fcef5, 0xff8adfff, 0xffd9ecff);
    private static final Palette CRIMSON = new Palette(0xffa43043, 0xffff9a73, 0xffdd766c, 0xffff795c, 0xffffd6c6);
    private static final Palette VIOLET = new Palette(0xff684299, 0xffdba8ec, 0xffac91e7, 0xffcb9aff, 0xffded8ff);

    public final ModeSetting preset;
    public final ModeSetting quality;
    public final ColorSetting planet, bands, rings, glow, stars;
    public final NumberSetting size, angle, height, tilt, motion, density;
    public final BooleanSetting showPlanet;
    public final AuroraLayer aurora = new AuroraLayer();
    public final BooleanSetting hideClouds, matchFog, otherDimensions;

    // Optional profile overrides, stored in CustomSky's extra config.
    public final NumberSetting lightAzimuth = new NumberSetting("lightAzimuth", "Light azimuth", -49, -180, 180, 1);
    public final NumberSetting lightElevation = new NumberSetting("lightElevation", "Light elevation", 24, -90, 90, 1);
    private final CustomSkyRenderer renderer = new CustomSkyRenderer();
    private boolean restoring;
    private boolean applyingPalette;

    public CustomSky() {
        super("CustomSky", "A procedural ringed planet, aurora curtains, and stars", Category.VISUAL);
        showPlanet = add(new BooleanSetting("showPlanet", "Ringed planet", true));
        showPlanet.tooltip("Show the procedural planet and its original sky.");
        add(aurora.enabled);

        preset = add(new ModeSetting("preset", "Preset", "Gold Giant",
                "Gold Giant", "Ice Giant", "Crimson", "Violet", CUSTOM));
        preset.tooltip("Choose a palette or edit any color to switch to Custom.");

        group("colors", "Colors", false);
        planet = add(new ColorSetting("planetColor", "Planet color", GOLD.planet()));
        bands = add(new ColorSetting("bandColor", "Band color", GOLD.bands()));
        rings = add(new ColorSetting("ringColor", "Ring color", GOLD.rings()));
        glow = add(new ColorSetting("glowColor", "Glow color", GOLD.glow()));
        stars = add(new ColorSetting("starColor", "Star color", GOLD.stars()));
        planet.tooltip("The base color of the planet's atmosphere.");
        bands.tooltip("The secondary color of the planet's cloud bands.");
        rings.tooltip("The color and opacity of the rings.");
        glow.tooltip("The color and intensity of the atmospheric rim.");
        stars.tooltip("The color and brightness of the stars.");

        group("placement", "Planet placement", false);
        size = add(new NumberSetting("size", "Planet size", 13, 5, 23, 0.5));
        angle = add(new NumberSetting("angle", "Horizontal angle", 0, -180, 180, 1));
        height = add(new NumberSetting("height", "Height", 28, 8, 80, 1));
        tilt = add(new NumberSetting("tilt", "Ring tilt", -22, -90, 90, 1));
        size.tooltip("The planet's angular radius in degrees.");
        angle.tooltip("Compass angle in degrees. South is 0 and west is 90.");
        height.tooltip("Degrees above the horizon.");
        tilt.tooltip("Rotate the ring plane around the planet's center.");

        group("skyOptions", "Sky options", false);
        quality = add(new ModeSetting("quality", "Quality", "High", "Low", "High"));
        motion = add(new NumberSetting("motion", "Motion speed", 1, 0, 3, 0.05));
        density = add(new NumberSetting("density", "Star density", 0.4, 0, 1, 0.05));
        hideClouds = add(new BooleanSetting("hideClouds", "Hide clouds", true));
        matchFog = add(new BooleanSetting("matchFog", "Match fog to sky", true));
        otherDimensions = add(new BooleanSetting("otherDimensions", "Nether and End", false));
        quality.tooltip("Low uses fewer cloud noise layers and omits the finest ring details.");
        motion.tooltip("Set to 0 to freeze the sky at its current position.");
        density.tooltip("Set to 0 to hide all stars.");
        hideClouds.tooltip("Hide Minecraft's clouds while this sky is active.");
        matchFog.tooltip("Tint ordinary distance fog black.");
        otherDimensions.tooltip("Also use this sky in the Nether and End.");

        group("auroraColors", "Aurora colors", false);
        add(aurora.preset);
        add(aurora.base);
        add(aurora.accent);
        group("auroraCurtains", "Aurora curtains", false);
        add(aurora.intensity);
        add(aurora.coverage);
        add(aurora.speed);
        add(aurora.detail);
        add(aurora.always);
        add(aurora.quality);
        group("auroraCelestials", "Aurora stars", false);
        add(aurora.stars);
        add(aurora.density);
        add(aurora.meteors);
        add(aurora.frequency);
    }

    public static CustomSky current() {
        return ScrimmyClient.MODULES.find(CustomSky.class);
    }

    public CustomSkyRenderer renderer() {
        return renderer;
    }

    public boolean shouldRender(ClientLevel level, Camera camera) {
        if (!enabled() || level == null) return false;
        var dimension = level.dimension();
        if (!Level.OVERWORLD.equals(dimension) && !(otherDimensions.get()
                && (Level.NETHER.equals(dimension) || Level.END.equals(dimension)))) return false;
        FogType fluid = camera.getFluidInCamera();
        return fluid != FogType.LAVA && fluid != FogType.POWDER_SNOW
                && !(camera.entity() instanceof LivingEntity entity
                && (entity.hasEffect(MobEffects.BLINDNESS) || entity.hasEffect(MobEffects.DARKNESS)));
    }

    @Override protected void onSettingChanged(Setting<?> setting) {
        if (setting == aurora.enabled && !aurora.enabled.get()) aurora.close();
        if (restoring || applyingPalette) return;
        if (setting == preset) {
            applyPalette();
        } else if (setting == planet || setting == bands || setting == rings || setting == glow || setting == stars) {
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
            stars.set(palette.stars());
        } finally {
            applyingPalette = false;
        }
    }

    @Override public void initialize() {
        aurora.initialize();
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> onDisable());
    }

    @Override protected void onDisable() {
        renderer.close();
        aurora.close();
    }
}
