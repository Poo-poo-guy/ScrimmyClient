package com.scrimmy.client.render;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import com.scrimmy.client.module.visual.CustomSky;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.slf4j.Logger;

import java.nio.ByteBuffer;
import java.util.OptionalInt;
import java.util.function.Supplier;

public final class CustomSkyRenderer implements AutoCloseable {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Supplier<String> LABEL = () -> "Scrimmy ringed planet";
    private static final String UNIFORM = "CustomSky";
    private static final int SKY_BYTES = (16 + 8 * 4) * Float.BYTES;
    private static final double CYCLE = 2 * Math.PI;
    private static final double PHASE_PER_NANO = CYCLE / (1800.0 * 1_000_000_000);
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("scrimmyclient", "core/custom_sky");
    private static final RenderPipeline PIPELINE = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("scrimmyclient", "pipeline/custom_sky"))
            .withVertexShader(SHADER)
            .withFragmentShader(SHADER)
            .withUniform(UNIFORM, UniformType.UNIFORM_BUFFER)
            .withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
            .withCull(false)
            .withBlend(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA)
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .withDepthWrite(false)
            .build();

    private final Matrix4f cameraToWorld = new Matrix4f();
    private MappableRingBuffer uniforms;
    private long lastTime;
    private double phase;
    private double motionSeconds;
    private boolean failed, loggedFailure;

    boolean ready() {
        if (failed) return false;
        // Register with the device's lazy pipeline cache. Vanilla treats failures in its
        // global shader reload list as fatal, so validate before replacing the sky pass.
        try {
            if (RenderSystem.getDevice().precompilePipeline(PIPELINE).isValid()) {
                loggedFailure = false;
                return true;
            }
            fail(null);
        } catch (RuntimeException error) {
            fail(error);
        }
        return false;
    }

    void render(RenderTarget target, Camera camera, CustomSky sky) {
        try {
            draw(target, camera, sky);
        } catch (RuntimeException error) {
            fail(error);
        }
    }

    private void draw(RenderTarget target, Camera camera, CustomSky sky) {
        if (uniforms == null) {
            uniforms = new MappableRingBuffer(LABEL, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE,
                    SKY_BYTES);
        }
        long now = System.nanoTime();
        if (lastTime != 0) {
            double elapsedNanos = (now - lastTime) * sky.motion.get();
            phase = (phase + elapsedNanos * PHASE_PER_NANO) % CYCLE;
            motionSeconds += elapsedNanos * 1.0e-9;
        }
        lastTime = now;

        var buffer = uniforms.currentBuffer();
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        try (var mapped = encoder.mapBuffer(buffer, false, true)) {
            ByteBuffer data = mapped.data();
            // Camera.setup has already interpolated these angles using this frame's partial tick.
            cameraToWorld.rotationYXZ((float) Math.PI - (float) Math.toRadians(camera.yRot()),
                    -(float) Math.toRadians(camera.xRot()), 0f).get(0, data);
            data.position(16 * Float.BYTES);
            putColor(data, sky.planet.get());
            putColor(data, sky.bands.get());
            putColor(data, sky.rings.get());
            putColor(data, sky.glow.get());
            data.putFloat((float) Math.sin(Math.toRadians(sky.size.get())));
            data.putFloat((float) Math.toRadians(sky.angle.get()));
            data.putFloat((float) Math.toRadians(sky.height.get()));
            data.putFloat((float) Math.toRadians(sky.tilt.get()));
            data.putFloat((float) phase).putFloat(0f);
            data.putFloat("High".equals(sky.quality.get()) ? 1f : 0f).putFloat((float) motionSeconds);
            // The centered focal lengths retain zoom without importing any view or projection offsets.
            var projection = BlockEspCamera.worldProjection();
            data.putFloat(1f / projection.m00()).putFloat(1f / projection.m11()).putFloat(0).putFloat(0);
            double azimuth = Math.toRadians(sky.lightAzimuth.get());
            double elevation = Math.toRadians(sky.lightElevation.get());
            data.putFloat((float) (Math.sin(azimuth) * Math.cos(elevation)));
            data.putFloat((float) Math.sin(elevation));
            data.putFloat((float) (-Math.cos(azimuth) * Math.cos(elevation))).putFloat(0);
        }
        try (var pass = encoder.createRenderPass(LABEL, target.getColorTextureView(), OptionalInt.empty())) {
            pass.setPipeline(PIPELINE);
            pass.setUniform(UNIFORM, buffer);
            pass.draw(0, 3);
        }
        uniforms.rotate();
    }

    private static void putColor(ByteBuffer data, int argb) {
        data.putFloat(((argb >>> 16) & 255) / 255f);
        data.putFloat(((argb >>> 8) & 255) / 255f);
        data.putFloat((argb & 255) / 255f);
        data.putFloat((argb >>> 24) / 255f);
    }

    private void fail(RuntimeException error) {
        if (!loggedFailure) {
            LOG.error("CustomSky planet is disabled until resources reload because its shader or render pass failed.", error);
        }
        failed = true;
        loggedFailure = true;
        close();
    }

    void reload() {
        close();
        failed = false;
    }

    @Override public void close() {
        if (uniforms != null) {
            uniforms.close();
            uniforms = null;
        }
        lastTime = 0;
    }
}
