package com.scrimmy.client.render;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.resource.ResourceHandle;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import com.scrimmy.client.module.visual.CustomSky;
import com.scrimmy.client.setting.BooleanSetting;
import com.scrimmy.client.setting.ColorSetting;
import com.scrimmy.client.setting.ModeSetting;
import com.scrimmy.client.setting.NumberSetting;
import com.scrimmy.client.setting.Setting;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import org.joml.Matrix4f;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.Supplier;

public final class AuroraLayer implements AutoCloseable, Runnable {
    public static final String UNIFORM = "AuroraConfig";
    private static final String CUSTOM = "Custom";
    private static final Supplier<String> LABEL = () -> "Scrimmy sky layers";
    private static final Logger LOG = LogUtils.getLogger();
    private static final int BUFFER_BYTES = (16 + 8 * 4) * Float.BYTES;
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("scrimmyclient", "core/aurora");
    private static final RenderPipeline AURORA = pipeline("aurora");
    private static final RenderPipeline STARS = pipeline("sky_stars");
    // Opaque: this is the sky's base color, and every other layer draws over it.
    private static final RenderPipeline HORIZON = base("horizon").build();

    private static RenderPipeline pipeline(String name) {
        return base(name).withBlend(BlendFunction.ADDITIVE).build();
    }

    private static RenderPipeline.Builder base(String name) {
        return RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("scrimmyclient", "pipeline/" + name))
                .withVertexShader(SHADER)
                .withFragmentShader(Identifier.fromNamespaceAndPath("scrimmyclient", "core/" + name))
                .withUniform(UNIFORM, UniformType.UNIFORM_BUFFER)
                .withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
                .withCull(false)
                .withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST).withDepthWrite(false);
    }

    public final BooleanSetting enabled = toggle("aurora", "Aurora", true, "Show animated curtains in the sky.");
    public final ModeSetting preset = new ModeSetting("auroraPreset", "Color preset", "Purple",
            "Purple", "Green", "Cyan", "Rainbow", CUSTOM);
    public final ColorSetting base = new ColorSetting("auroraBase", "Curtain base", 0xffe256ff);
    public final ColorSetting accent = new ColorSetting("auroraAccent", "Curtain accent", 0xff7655ff);
    public final NumberSetting intensity = number("auroraIntensity", "Intensity", 70, 0, 100, 1, "Adjust curtain brightness.");
    public final NumberSetting coverage = number("auroraCoverage", "Height", 60, 10, 100, 1, "Adjust how high the curtains reach.");
    public final NumberSetting speed = number("auroraSpeed", "Speed", 1, 0, 3, 0.05, "Adjust curtain drift and shimmer. Zero freezes the curtains.");
    public final NumberSetting legacyDetail = number("auroraDetail", "Curtain detail", 65, 0, 100, 1,
            "Preserve the curtain detail saved by earlier CustomSky versions.");
    public final BooleanSetting stars = toggle("skyStars", "Stars", true, "Show crisp, softly twinkling stars.");
    public final NumberSetting density = number("skyStarDensity", "Star density", 58, 0, 100, 1, "Adjust how many stars appear.");
    public final NumberSetting brightness = number("skyStarBrightness", "Star brightness", 80, 0, 100, 1, "Adjust how bright the stars appear.");
    public final BooleanSetting meteors = toggle("skyMeteors", "Shooting stars", true, "Show occasional shooting stars and their fading trails.");
    public final NumberSetting frequency = number("skyMeteorFrequency", "Frequency", 4, 1, 15, 1, "Approximate shooting stars per minute.");
    public final BooleanSetting horizon = toggle("horizon", "Horizon glow", true, "Show a soft band of light around the horizon.");
    public final ModeSetting horizonMode = new ModeSetting("horizonColorMode", "Color source", "Match aurora",
            "Match aurora", CUSTOM);
    public final ColorSetting horizonColor = new ColorSetting("horizonColor", "Glow color", 0xffc86ae8);
    public final NumberSetting horizonIntensity = number("horizonIntensity", "Brightness", 70, 0, 100, 1, "Adjust how bright the glow is.");
    public final NumberSetting horizonHeight = number("horizonHeight", "Band height", 10, 3, 30, 1, "Degrees the glow reaches above the horizon.");
    public final NumberSetting horizonHaze = number("horizonHaze", "Terrain haze", 35, 0, 100, 1,
            "Fade distant terrain into the glow. Higher values hide more.");
    public final ModeSetting quality = new ModeSetting("auroraQuality", "Quality", "Medium", "Low", "Medium", "High");

    private final Matrix4f cameraToWorld = new Matrix4f();
    private MappableRingBuffer uniforms;
    private GpuBuffer frameUniforms;
    private ResourceHandle<RenderTarget> target;
    private Camera camera;
    private CustomSky sky;
    private boolean skyActive, drawHorizon, drawAurora, drawStars, drawPlanet;
    private boolean horizonFailed, horizonFailureLogged;
    private boolean auroraFailed, starsFailed;
    private boolean auroraFailureLogged, starsFailureLogged;
    private long lastTime;
    private double seconds, curtainSeconds;
    private boolean irisChecked, irisLogged, irisUnavailable;
    private MethodHandle shaderPackActive;

    public AuroraLayer() {
        preset.tooltip("Choose a curtain palette or set both colors with Custom.");
        base.tooltip("Color along the bright bottom edge.");
        accent.tooltip("Color toward the top of the curtain.");
        horizonMode.tooltip("Follow the aurora color or pick your own.");
        horizonColor.tooltip("The color of the glow and terrain haze.");
        quality.tooltip("Adjust the number of curtain layers and noise octaves.");
    }

    private static NumberSetting number(String key, String label, double initial, double min, double max,
                                        double step, String tooltip) {
        var setting = new NumberSetting(key, label, initial, min, max, step);
        setting.tooltip(tooltip);
        return setting;
    }

    private static BooleanSetting toggle(String key, String label, boolean initial, String tooltip) {
        var setting = new BooleanSetting(key, label, initial);
        setting.tooltip(tooltip);
        return setting;
    }

    public boolean settingVisible(Setting<?> setting) {
        return setting != legacyDetail && ((setting != base && setting != accent) || CUSTOM.equals(preset.get()))
                && (setting != horizonColor || CUSTOM.equals(horizonMode.get()));
    }

    public void initialize(CustomSkyRenderer planet) {
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloader(SHADER,
                (ResourceManagerReloadListener) manager -> {
                    close();
                    planet.reload();
                    auroraFailed = false;
                    starsFailed = false;
                    horizonFailed = false;
                });
    }

    private boolean starsRequested() {
        return meteors.get() || (stars.get() && density.get() > 0 && brightness.get() > 0);
    }

    public boolean requested() {
        return enabled.get() && intensity.get() > 0 || starsRequested() || horizonRequested();
    }

    private boolean horizonRequested() {
        return horizon.get() && horizonIntensity.get() > 0;
    }

    /** True while the glow can be drawn, so the fog only takes its color when the sky does too. */
    public boolean horizonActive() {
        return horizonRequested() && !horizonFailed;
    }

    /** Glow color with brightness applied, as opaque-independent RGB components from 0 to 1. */
    public float[] horizonRgb() {
        int color = CUSTOM.equals(horizonMode.get()) ? horizonColor.get() : switch (preset.get()) {
            case "Green" -> 0xff52f6a0;
            case "Cyan" -> 0xff34f2ec;
            case CUSTOM -> base.get();
            default -> base.defaultValue();
        };
        float strength = horizonIntensity.get().floatValue() * 0.01f * ((color >>> 24) / 255f);
        return new float[] {(color >> 16 & 255) / 255f * strength, (color >> 8 & 255) / 255f * strength,
                (color & 255) / 255f * strength};
    }

    public void beginFrame() {
        skyActive = false;
        frameUniforms = null;
    }

    public boolean skyActive() {
        return skyActive;
    }

    public GpuBuffer frameUniforms() {
        return frameUniforms;
    }

    private boolean ready(RenderPipeline pipeline) {
        try {
            if (RenderSystem.getDevice().precompilePipeline(pipeline).isValid()) {
                if (pipeline == AURORA) auroraFailureLogged = false;
                else if (pipeline == STARS) starsFailureLogged = false;
                else horizonFailureLogged = false;
                return true;
            }
            fail(pipeline, null);
        } catch (RuntimeException error) {
            fail(pipeline, error);
        }
        return false;
    }

    public boolean blockedByIris() {
        if (irisUnavailable) return true;
        try {
            if (!irisChecked) {
                irisChecked = true;
                if (FabricLoader.getInstance().isModLoaded("iris")) {
                    Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                    var lookup = MethodHandles.publicLookup();
                    Object iris = lookup.findStatic(api, "getInstance", MethodType.methodType(api)).invoke();
                    shaderPackActive = lookup.findVirtual(api, "isShaderPackInUse", MethodType.methodType(boolean.class))
                            .bindTo(iris);
                }
            }
            boolean active = shaderPackActive != null && (boolean) shaderPackActive.invokeExact();
            if (active && !irisLogged) {
                LOG.info("CustomSky is suspended while an Iris shader pack is active.");
                close();
            }
            irisLogged = active;
            return active;
        } catch (Throwable error) {
            if (error instanceof Error fatal && !(fatal instanceof LinkageError)) throw fatal;
            LOG.warn("CustomSky was suspended because Iris shader pack status could not be read.", error);
            irisUnavailable = true;
            close();
            return true;
        }
    }

    public ResourceHandle<RenderTarget> schedule(FrameGraphBuilder graph, ResourceHandle<RenderTarget> main,
                                                  Camera camera, CustomSky sky) {
        skyActive = true;
        drawHorizon = horizonActive() && ready(HORIZON);
        drawAurora = enabled.get() && intensity.get() > 0 && !auroraFailed && ready(AURORA);
        drawStars = starsRequested() && !starsFailed && ready(STARS);
        drawPlanet = sky.showPlanet.get() && sky.renderer().ready();
        if (!drawHorizon && !drawAurora && !drawStars && uniforms != null) close();
        if (!drawHorizon && !drawAurora && !drawStars && !drawPlanet) return main;

        var pass = graph.addPass("custom sky layers");
        target = pass.readsAndWrites(main);
        this.sky = sky;
        this.camera = camera;
        pass.executes(this);
        return target;
    }

    @Override public void run() {
        try {
            RenderTarget output = target.get();
            if (drawHorizon || drawStars || drawAurora) {
                try {
                    upload(output);
                } catch (RuntimeException error) {
                    if (drawHorizon) fail(HORIZON, error);
                    if (drawStars) fail(STARS, error);
                    if (drawAurora) fail(AURORA, error);
                    close();
                }
            }
            if (drawHorizon && frameUniforms != null) draw(output, HORIZON);
            if (drawStars && frameUniforms != null) draw(output, STARS);
            if (drawPlanet) sky.renderer().render(output, camera, sky);
            if (drawAurora && frameUniforms != null) draw(output, AURORA);
        } finally {
            target = null;
            sky = null;
            camera = null;
        }
    }

    private void upload(RenderTarget output) {
        if (uniforms == null) {
            uniforms = new MappableRingBuffer(LABEL, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, BUFFER_BYTES);
        } else {
            // Fence after the previous frame's sky pass and reflection fallback have both read this slot.
            uniforms.rotate();
        }
        long now = System.nanoTime();
        if (lastTime != 0) {
            double elapsed = (now - lastTime) * 1.0e-9;
            if (drawStars) seconds += elapsed;
            if (drawAurora) curtainSeconds += elapsed * speed.get();
        }
        lastTime = now;

        var buffer = uniforms.currentBuffer();
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        try (var mapped = encoder.mapBuffer(buffer, false, true)) {
            var data = mapped.data();
            cameraToWorld.rotationYXZ((float) Math.PI - (float) Math.toRadians(camera.yRot()),
                    -(float) Math.toRadians(camera.xRot()), 0f).get(0, data);
            data.position(16 * Float.BYTES);
            var projection = BlockEspCamera.worldProjection();
            data.putFloat(1f / projection.m00()).putFloat(1f / projection.m11())
                    .putFloat(2f / output.height / projection.m11()).putFloat(0f);
            data.putFloat((float) curtainSeconds).putFloat((float) seconds)
                    .putFloat(0f).putFloat(drawAurora ? intensity.get().floatValue() * 0.01f : 0f);
            if (drawAurora) {
                data.putFloat(coverage.get().floatValue() * 0.01f).putFloat(legacyDetail.get().floatValue() * 0.01f)
                        .putFloat(switch (quality.get()) { case "Low" -> 0f; case "High" -> 2f; default -> 1f; })
                        .putFloat("Rainbow".equals(preset.get()) ? 1f : 0f);
            } else {
                data.position(data.position() + 4 * Float.BYTES);
            }
            data.putFloat(drawStars && stars.get() ? density.get().floatValue() * 0.01f : 0f)
                    .putFloat(drawStars && meteors.get() ? frequency.get().floatValue() : 0f)
                    .putFloat(brightness.get().floatValue() * 0.01f).putFloat(0f);
            if (drawHorizon) {
                float[] rgb = horizonRgb();
                data.putFloat(rgb[0]).putFloat(rgb[1]).putFloat(rgb[2]).putFloat(1f);
                data.putFloat((float) Math.toRadians(horizonHeight.get()));
            } else {
                data.putFloat(0f).putFloat(0f).putFloat(0f).putFloat(0f).putFloat(0f);
            }
            data.putFloat(0f).putFloat(0f).putFloat(0f);
            if (drawAurora) putColors(data);
        }
        frameUniforms = buffer;
    }

    private void draw(RenderTarget output, RenderPipeline pipeline) {
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        try (var pass = encoder.createRenderPass(LABEL, output.getColorTextureView(), OptionalInt.empty(),
                output.getDepthTextureView(), OptionalDouble.empty())) {
            pass.setPipeline(pipeline);
            pass.setUniform(UNIFORM, frameUniforms);
            pass.draw(0, 3);
        } catch (RuntimeException error) {
            fail(pipeline, error);
        }
    }

    private void putColors(ByteBuffer data) {
        switch (preset.get()) {
            case "Green" -> { putColor(data, 0xff52f6a0); putColor(data, 0xff35c4ea); }
            case "Cyan" -> { putColor(data, 0xff34f2ec); putColor(data, 0xff5280ff); }
            case CUSTOM -> { putColor(data, base.get()); putColor(data, accent.get()); }
            default -> { putColor(data, base.defaultValue()); putColor(data, accent.defaultValue()); }
        }
    }

    private static void putColor(ByteBuffer data, int argb) {
        data.putFloat((argb >> 16 & 255) / 255f).putFloat((argb >> 8 & 255) / 255f)
                .putFloat((argb & 255) / 255f).putFloat((argb >>> 24) / 255f);
    }

    private void fail(RenderPipeline pipeline, RuntimeException error) {
        boolean logged = pipeline == AURORA ? auroraFailureLogged
                : pipeline == STARS ? starsFailureLogged : horizonFailureLogged;
        if (!logged) {
            String layer = pipeline == AURORA ? "aurora" : pipeline == STARS ? "starfield" : "horizon glow";
            LOG.error("CustomSky " + layer + " is disabled until resources reload because its shader or render pass failed.", error);
        }
        if (pipeline == AURORA) auroraFailed = auroraFailureLogged = true;
        else if (pipeline == STARS) starsFailed = starsFailureLogged = true;
        else horizonFailed = horizonFailureLogged = true;
    }

    @Override public void close() {
        if (uniforms != null) {
            uniforms.close();
            uniforms = null;
        }
        frameUniforms = null;
        lastTime = 0;
    }
}
