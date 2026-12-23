package com.scrimmy.client.module.visual.reflections;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import com.scrimmy.client.module.visual.CustomSky;
import com.scrimmy.client.render.AuroraLayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.slf4j.Logger;

import java.util.OptionalInt;
import java.util.function.Supplier;

final class ReflectionRenderer implements AutoCloseable {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String CONFIG = "ReflectionConfig";
    private static final int UNIFORM_BYTES = (3 * 16 + 5 * 4) * Float.BYTES;
    private static final Supplier<String> TRACE_LABEL = () -> "Scrimmy Reflections trace";
    private static final Supplier<String> COMPOSITE_LABEL = () -> "Scrimmy Reflections composite";
    private static final RenderPipeline TRACE = pipeline("reflections_trace").build();
    private static final RenderPipeline TRACE_CUSTOM_SKY = pipeline("reflections_trace")
            .withLocation(Identifier.fromNamespaceAndPath("scrimmyclient", "pipeline/reflections_trace_custom_sky"))
            .withShaderDefine("REFLECT_CUSTOM_SKY").withUniform(AuroraLayer.UNIFORM, UniformType.UNIFORM_BUFFER).build();
    private static final RenderPipeline COMPOSITE = pipeline("reflections_composite").withSampler("Reflection").build();

    private enum Quality {
        LOW(0.5f, 16, 3), MEDIUM(0.67f, 26, 5), HIGH(0.83f, 36, 7), ULTRA(1f, 52, 9);

        final float scale;
        final int steps;
        final int taps;

        Quality(float scale, int steps, int taps) {
            this.scale = scale;
            this.steps = steps;
            this.taps = taps;
        }

        static Quality from(String name) {
            return switch (name) {
                case "Low" -> LOW;
                case "High" -> HIGH;
                case "Ultra" -> ULTRA;
                default -> MEDIUM;
            };
        }
    }

    private final Matrix4f inverseProjection = new Matrix4f();
    private MappableRingBuffer uniforms;
    private TextureTarget original;
    private TextureTarget reflection;
    private boolean customSkyTraceFailed;

    private static RenderPipeline.Builder pipeline(String name) {
        return RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("scrimmyclient", "pipeline/" + name))
                .withVertexShader(Identifier.fromNamespaceAndPath("scrimmyclient", "core/reflections_screen"))
                .withFragmentShader(Identifier.fromNamespaceAndPath("scrimmyclient", "core/" + name))
                .withSampler("SceneColor").withSampler("SceneDepth")
                .withUniform(CONFIG, UniformType.UNIFORM_BUFFER)
                .withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
                .withCull(false).withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST).withDepthWrite(false);
    }

    void draw(Reflections settings, GameRenderer game, Matrix4fc projection, Matrix4fc view, float partialTick) {
        RenderTarget main = game.getMinecraft().getMainRenderTarget();
        if (main.getColorTextureView() == null || main.getDepthTextureView() == null) {
            throw new IllegalStateException("The world color or depth attachment is missing.");
        }
        Quality quality = Quality.from(settings.quality.get());
        prepare(main, quality);

        var camera = game.getMainCamera();
        var level = game.getMinecraft().level;
        if (level == null) return;
        var pos = camera.position();
        int sky = camera.attributeProbe().getValue(EnvironmentAttributes.SKY_COLOR, partialTick);
        var customSky = CustomSky.current().aurora;
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        var buffer = uniforms.currentBuffer();
        try (var mapped = encoder.mapBuffer(buffer, false, true)) {
            var data = mapped.data();
            projection.get(0, data);
            projection.invert(inverseProjection).get(64, data);
            view.get(128, data);
            data.position(192);
            data.putFloat(wrapPosition(pos.x)).putFloat(wrapPosition(pos.y)).putFloat(wrapPosition(pos.z))
                    .putFloat(((level.getGameTime() % 1600L) + partialTick) / 1600f);
            data.putFloat(percent(settings.intensity.get())).putFloat(percent(settings.wetness.get()))
                    .putFloat(percent(settings.roughness.get())).putFloat(percent(settings.fresnel.get()));
            data.putFloat(settings.distance.get().floatValue()).putFloat(quality.steps)
                    .putFloat(quality.taps).putFloat(settings.sides.get() ? 0.12f : 0f);
            data.putFloat(level.getRainLevel(partialTick)).putFloat(settings.ripples.get() ? 1f : 0f)
                    .putFloat(settings.skyTint.get() ? 1f : 0f).putFloat(0f);
            data.putFloat(((sky >>> 16) & 255) / 255f).putFloat(((sky >>> 8) & 255) / 255f)
                    .putFloat((sky & 255) / 255f).putFloat(customSky.skyActive() ? 1f : 0f);
        }

        trace(encoder, main, buffer, customSky.frameUniforms());
        encoder.copyTextureToTexture(main.getColorTexture(), original.getColorTexture(),
                0, 0, 0, 0, 0, main.width, main.height);
        composite(encoder, main, buffer);
        uniforms.rotate();
    }

    private void prepare(RenderTarget main, Quality quality) {
        if (uniforms == null) {
            var device = RenderSystem.getDevice();
            if (!device.precompilePipeline(TRACE).isValid() || !device.precompilePipeline(COMPOSITE).isValid()) {
                throw new IllegalStateException("A reflection shader failed to compile or link.");
            }
            uniforms = new MappableRingBuffer(TRACE_LABEL, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE,
                    UNIFORM_BYTES);
        }
        if (original == null) {
            original = new TextureTarget("Scrimmy Reflections scene", main.width, main.height, false);
        } else if (original.width != main.width || original.height != main.height) {
            original.resize(main.width, main.height);
        }
        int width = Math.max(1, Math.round(main.width * quality.scale));
        int height = Math.max(1, Math.round(main.height * quality.scale));
        if (reflection == null) {
            reflection = new TextureTarget("Scrimmy Reflections layer", width, height, false);
        } else if (reflection.width != width || reflection.height != height) {
            reflection.resize(width, height);
        }
    }

    private void trace(CommandEncoder encoder, RenderTarget main, GpuBuffer buffer, GpuBuffer sky) {
        boolean reflectSky = sky != null && customSkyTraceReady();
        var samplers = RenderSystem.getSamplerCache();
        try (var pass = encoder.createRenderPass(TRACE_LABEL, reflection.getColorTextureView(), OptionalInt.empty())) {
            pass.setPipeline(reflectSky ? TRACE_CUSTOM_SKY : TRACE);
            if (reflectSky) pass.setUniform(AuroraLayer.UNIFORM, sky);
            pass.setUniform(CONFIG, buffer);
            pass.bindTexture("SceneColor", main.getColorTextureView(), samplers.getClampToEdge(FilterMode.LINEAR));
            pass.bindTexture("SceneDepth", main.getDepthTextureView(), samplers.getClampToEdge(FilterMode.NEAREST));
            pass.draw(0, 3);
        }
    }

    private boolean customSkyTraceReady() {
        if (customSkyTraceFailed) return false;
        try {
            if (RenderSystem.getDevice().precompilePipeline(TRACE_CUSTOM_SKY).isValid()) return true;
            LOG.warn("CustomSky reflection sampling is unavailable. Reflections will use the black sky fallback.");
        } catch (RuntimeException error) {
            LOG.warn("CustomSky reflection sampling is unavailable. Reflections will use the black sky fallback.", error);
        }
        customSkyTraceFailed = true;
        return false;
    }

    private void composite(CommandEncoder encoder, RenderTarget main, GpuBuffer buffer) {
        var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        try (var pass = encoder.createRenderPass(COMPOSITE_LABEL, main.getColorTextureView(), OptionalInt.empty())) {
            pass.setPipeline(COMPOSITE);
            pass.setUniform(CONFIG, buffer);
            pass.bindTexture("SceneColor", original.getColorTextureView(), nearest);
            pass.bindTexture("SceneDepth", main.getDepthTextureView(), nearest);
            pass.bindTexture("Reflection", reflection.getColorTextureView(), nearest);
            pass.draw(0, 3);
        }
    }

    private static float percent(double value) {
        return (float) (value / 100);
    }

    private static float wrapPosition(double position) {
        return (float) (position - Math.floor(position / 4096) * 4096);
    }

    @Override public void close() {
        if (uniforms != null) uniforms.close();
        if (original != null) original.destroyBuffers();
        if (reflection != null) reflection.destroyBuffers();
    }
}
