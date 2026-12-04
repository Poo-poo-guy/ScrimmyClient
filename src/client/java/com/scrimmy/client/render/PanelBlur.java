package com.scrimmy.client.render;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.theme.GlassStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryStack;

import java.util.OptionalInt;
import java.util.function.Supplier;

/** One blur of the scene per frame, shared by every glass surface. */
public final class PanelBlur implements AutoCloseable {
    private static final RenderPipeline PIPELINE = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("scrimmyclient", "pipeline/glass_blur"))
            .withVertexShader("core/screenquad").withFragmentShader("post/box_blur")
            .withSampler("InSampler").withUniform("SamplerInfo", UniformType.UNIFORM_BUFFER)
            .withUniform("BlurConfig", UniformType.UNIFORM_BUFFER).build());
    private static final Supplier<String> PASS_NAME = () -> "Scrimmy glass blur";
    private static TextureTarget scratch, blurred;
    private static TextureSetup sharedTexture;
    private static GpuSampler bilinear;
    private static GpuBuffer horizontalSizes, verticalSizes, horizontalConfig, verticalConfig;
    private static int currentRadius;
    private static long frame, captured = -1;
    private boolean requested;

    public static void beginFrame() { frame++; }

    public void capture(Minecraft client) {
        int strength = ScrimmyClient.THEME.blur.get().intValue();
        requested = strength > 0 && ThemeSurfaces.glass() > .001f;
        if (!requested || captured == frame) return;
        RenderTarget main = client.getMainRenderTarget();
        if (blurred == null || blurred.width != main.width || blurred.height != main.height) resize(main);
        int radius = GlassStyle.BLUR_BASE_RADIUS + strength * GlassStyle.BLUR_RADIUS_STEP;
        if (currentRadius != radius) configureRadius(radius);

        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        draw(encoder, main, scratch, horizontalSizes, horizontalConfig);
        draw(encoder, scratch, blurred, verticalSizes, verticalConfig);
        captured = frame;
    }

    private static void resize(RenderTarget main) {
        release();
        scratch = new TextureTarget("Scrimmy glass intermediate", Math.max(1, main.width / 2), Math.max(1, main.height / 2), false);
        blurred = new TextureTarget("Scrimmy glass scene", main.width, main.height, false);
        bilinear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        sharedTexture = TextureSetup.singleTexture(blurred.getColorTextureView(), bilinear);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            horizontalSizes = RenderSystem.getDevice().createBuffer(PASS_NAME, GpuBuffer.USAGE_UNIFORM,
                    Std140Builder.onStack(stack, 16).putVec2(scratch.width, scratch.height).putVec2(main.width, main.height).get());
            verticalSizes = RenderSystem.getDevice().createBuffer(PASS_NAME, GpuBuffer.USAGE_UNIFORM,
                    Std140Builder.onStack(stack, 16).putVec2(blurred.width, blurred.height).putVec2(scratch.width, scratch.height).get());
        }
    }

    private static void configureRadius(int radius) {
        if (horizontalConfig != null) horizontalConfig.close();
        if (verticalConfig != null) verticalConfig.close();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            horizontalConfig = RenderSystem.getDevice().createBuffer(PASS_NAME, GpuBuffer.USAGE_UNIFORM,
                    Std140Builder.onStack(stack, 16).putVec2(1, 0).putFloat(radius).putFloat(0).get());
            // Vertical taps read the half-resolution intermediate.
            verticalConfig = RenderSystem.getDevice().createBuffer(PASS_NAME, GpuBuffer.USAGE_UNIFORM,
                    Std140Builder.onStack(stack, 16).putVec2(0, 1).putFloat(radius / 2f).putFloat(0).get());
        }
        currentRadius = radius;
    }

    private static void draw(CommandEncoder encoder, RenderTarget from, RenderTarget to, GpuBuffer sizes, GpuBuffer config) {
        try (var pass = encoder.createRenderPass(PASS_NAME, to.getColorTextureView(), OptionalInt.empty())) {
            pass.setPipeline(PIPELINE);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("SamplerInfo", sizes);
            pass.setUniform("BlurConfig", config);
            pass.bindTexture("InSampler", from.getColorTextureView(), bilinear);
            pass.draw(0, 3);
        }
    }

    public TextureSetup texture() { return requested && captured == frame ? sharedTexture : null; }
    @Override public void close() { requested = false; }

    /** Called on resource reload and client shutdown, on the render thread. */
    public static void release() {
        if (horizontalSizes != null) horizontalSizes.close();
        if (verticalSizes != null) verticalSizes.close();
        if (horizontalConfig != null) horizontalConfig.close();
        if (verticalConfig != null) verticalConfig.close();
        if (scratch != null) scratch.destroyBuffers();
        if (blurred != null) blurred.destroyBuffers();
        horizontalSizes = verticalSizes = horizontalConfig = verticalConfig = null;
        scratch = blurred = null;
        bilinear = null;
        sharedTexture = null;
        currentRadius = 0;
        captured = -1;
    }
}
