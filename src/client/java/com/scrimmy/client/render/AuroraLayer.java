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
import com.scrimmy.client.setting.BooleanSetting;
import com.scrimmy.client.setting.ColorSetting;
import com.scrimmy.client.setting.ModeSetting;
import com.scrimmy.client.setting.NumberSetting;
import com.scrimmy.client.setting.Setting;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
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
    private static final Supplier<String> LABEL = () -> "Scrimmy Aurora";
    private static final Logger LOG = LogUtils.getLogger();
    private static final int BUFFER_BYTES = (16 + 6 * 4) * Float.BYTES;
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("scrimmyclient", "core/aurora");
    private static final RenderPipeline PIPELINE = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("scrimmyclient", "pipeline/aurora"))
            .withVertexShader(SHADER).withFragmentShader(SHADER)
            .withUniform(UNIFORM, UniformType.UNIFORM_BUFFER)
            .withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
            .withBlend(BlendFunction.ADDITIVE).withCull(false)
            .withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST).withDepthWrite(false).build();

    public final BooleanSetting enabled = toggle("aurora", "Aurora", false, "Show animated curtains in the sky.");
    public final ModeSetting preset = new ModeSetting("auroraPreset", "Color preset", "Purple",
            "Purple", "Green", "Cyan", "Rainbow", CUSTOM);
    public final ColorSetting base = new ColorSetting("auroraBase", "Curtain base", 0xffe256ff);
    public final ColorSetting accent = new ColorSetting("auroraAccent", "Curtain accent", 0xff7655ff);
    public final NumberSetting intensity = number("auroraIntensity", "Intensity", 70, 0, 100, 1, "Adjust curtain brightness.");
    public final NumberSetting coverage = number("auroraCoverage", "Height / coverage", 60, 10, 100, 1, "Adjust how high the curtains reach.");
    public final NumberSetting speed = number("auroraSpeed", "Speed", 1, 0, 3, 0.05, "Adjust curtain drift and shimmer. Zero freezes the curtains.");
    public final NumberSetting detail = number("auroraDetail", "Curtain detail", 65, 0, 100, 1, "Adjust the strength of the fine streaks.");
    public final BooleanSetting always = toggle("auroraAlways", "Always visible", false, "Keep the aurora visible in daylight.");
    public final BooleanSetting stars = toggle("auroraStars", "Stars", true, "Add a brighter star field behind the curtains.");
    public final NumberSetting density = number("auroraDensity", "Star density", 58, 0, 100, 1, "Adjust the number of aurora stars.");
    public final BooleanSetting meteors = toggle("auroraMeteors", "Shooting stars", true, "Show occasional shooting stars and their fading trails.");
    public final NumberSetting frequency = number("auroraFrequency", "Frequency", 4, 1, 15, 1, "Approximate shooting stars per minute.");
    public final ModeSetting quality = new ModeSetting("auroraQuality", "Quality", "Medium", "Low", "Medium", "High");

    private final Matrix4f cameraToWorld = new Matrix4f();
    private MappableRingBuffer uniforms;
    private GpuBuffer frameUniforms;
    private ResourceHandle<RenderTarget> target;
    private Camera camera;
    private ClientLevel level;
    private long lastTime;
    private double seconds, curtainSeconds;
    private boolean failed, irisChecked, irisLogged;
    private MethodHandle shaderPackActive;

    public AuroraLayer() {
        preset.tooltip("Choose a curtain palette or set both colors with Custom.");
        base.tooltip("Color along the bright bottom edge.");
        accent.tooltip("Color toward the top of the curtain.");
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
        return (setting != base && setting != accent) || CUSTOM.equals(preset.get());
    }

    public void initialize() {
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloader(SHADER,
                (ResourceManagerReloadListener) manager -> {
                    close();
                    failed = false;
                });
    }

    public void beginFrame() {
        frameUniforms = null;
    }

    public GpuBuffer frameUniforms() {
        return frameUniforms;
    }

    public boolean ready() {
        if (!enabled.get() || failed || blockedByIris()) return false;
        try {
            if (RenderSystem.getDevice().precompilePipeline(PIPELINE).isValid()) return true;
            fail("Aurora shader failed to compile or link. Aurora is disabled until resources reload.", null);
        } catch (RuntimeException error) {
            fail("Aurora render pipeline is unavailable. Aurora is disabled until resources reload.", error);
        }
        return false;
    }

    private boolean blockedByIris() {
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
                LOG.info("Aurora is suspended while an Iris shader pack is active.");
                close();
            }
            irisLogged = active;
            return active;
        } catch (Throwable error) {
            if (error instanceof Error fatal && !(fatal instanceof LinkageError)) throw fatal;
            fail("Aurora could not check the Iris shader pack state and was disabled until resources reload.", error);
            irisChecked = false;
            return true;
        }
    }

    public ResourceHandle<RenderTarget> schedule(FrameGraphBuilder graph, ResourceHandle<RenderTarget> main,
                                                  ClientLevel level, Camera camera) {
        var pass = graph.addPass("aurora");
        target = pass.readsAndWrites(main);
        this.level = level;
        this.camera = camera;
        pass.executes(this);
        return target;
    }

    @Override public void run() {
        try {
            draw();
        } catch (RuntimeException error) {
            fail("Aurora could not render and was disabled until resources reload.", error);
        } finally {
            target = null;
            level = null;
            camera = null;
        }
    }

    private void draw() {
        float partialTick = camera.getPartialTickTime();
        float daylight = Level.OVERWORLD.equals(level.dimension())
                ? (float) Math.cos(Math.toRadians(camera.attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE, partialTick)))
                : -1f;
        float visibility = 1f - smoothstep(-0.19f, 0.075f, daylight);
        if (always.get()) visibility = 0.56f + 0.44f * visibility;
        visibility *= 1f - 0.56f * level.getRainLevel(partialTick) - 0.19f * level.getThunderLevel(partialTick);
        if (visibility <= 0.001f) return;

        if (uniforms == null) {
            uniforms = new MappableRingBuffer(LABEL, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, BUFFER_BYTES);
        } else {
            // Fence after the previous frame's sky pass and reflection fallback have both read this slot.
            uniforms.rotate();
        }
        long now = System.nanoTime();
        if (lastTime != 0) {
            double elapsed = (now - lastTime) * 1.0e-9;
            seconds += elapsed;
            curtainSeconds += elapsed * speed.get();
        }
        lastTime = now;

        var buffer = uniforms.currentBuffer();
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        RenderTarget output = target.get();
        try (var mapped = encoder.mapBuffer(buffer, false, true)) {
            var data = mapped.data();
            cameraToWorld.rotationYXZ((float) Math.PI - (float) Math.toRadians(camera.yRot()),
                    -(float) Math.toRadians(camera.xRot()), 0f).get(0, data);
            data.position(16 * Float.BYTES);
            var projection = BlockEspCamera.worldProjection();
            data.putFloat(1f / projection.m00()).putFloat(1f / projection.m11())
                    .putFloat(2f / output.height / projection.m11()).putFloat(0f);
            data.putFloat((float) curtainSeconds).putFloat((float) seconds)
                    .putFloat(visibility).putFloat(intensity.get().floatValue() * 0.01f);
            data.putFloat(coverage.get().floatValue() * 0.01f).putFloat(detail.get().floatValue() * 0.01f)
                    .putFloat(switch (quality.get()) { case "Low" -> 0f; case "High" -> 2f; default -> 1f; })
                    .putFloat("Rainbow".equals(preset.get()) ? 1f : 0f);
            data.putFloat(stars.get() ? density.get().floatValue() * 0.01f : 0f)
                    .putFloat(meteors.get() ? frequency.get().floatValue() : 0f).putFloat(0f).putFloat(0f);
            putColors(data);
        }
        try (var pass = encoder.createRenderPass(LABEL, output.getColorTextureView(), OptionalInt.empty(),
                output.getDepthTextureView(), OptionalDouble.empty())) {
            pass.setPipeline(PIPELINE);
            pass.setUniform(UNIFORM, buffer);
            pass.draw(0, 3);
        }
        frameUniforms = buffer;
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

    private static float smoothstep(float min, float max, float value) {
        float x = Math.clamp((value - min) / (max - min), 0f, 1f);
        return x * x * (3f - 2f * x);
    }

    private void fail(String message, Throwable error) {
        LOG.error(message, error);
        failed = true;
        close();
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
