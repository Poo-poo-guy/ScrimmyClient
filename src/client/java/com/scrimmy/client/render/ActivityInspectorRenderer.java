package com.scrimmy.client.render;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.module.basefinding.ActivityInspector;
import com.scrimmy.client.module.basefinding.ActivityInspector.Plate;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;

public final class ActivityInspectorRenderer implements AutoCloseable {
    public static final int MAX_PLATES = 128;
    private static final float CHUNK_WIDTH = 16;
    private final ActivityInspector module;
    private final WorldOverlayRenderer geometry = new WorldOverlayRenderer("Scrimmy ActivityInspector");
    private final Matrix4f projection = new Matrix4f();
    private final FrustumIntersection frustum = new FrustumIntersection();
    private final Matrix4f textTransform = new Matrix4f();
    private final Label[] labels = new Label[MAX_PLATES];
    private ByteBufferBuilder textVertices;
    private MultiBufferSource.BufferSource textBuffers;
    private int labelCount;

    private record Label(String text, float x, float y, float z) {}

    public ActivityInspectorRenderer(ActivityInspector module) { this.module = module; }

    public void initialize() {
        geometry.reserve(MAX_PLATES * 20);
        textVertices = new ByteBufferBuilder(16384);
        textBuffers = MultiBufferSource.immediate(textVertices);
    }

    public void clear() {
        labelCount = 0;
        geometry.clear();
    }

    private boolean visible(Minecraft mc) {
        return module.enabled() && mc.player != null && mc.level != null && mc.level == module.world();
    }

    public void extract(WorldExtractionContext context) {
        clear();
        Minecraft mc = Minecraft.getInstance();
        if (!visible(mc) || module.plates().isEmpty()) return;

        geometry.begin(context.viewMatrix());
        projection.set(context.cullProjectionMatrix()).mul(context.viewMatrix());
        frustum.set(projection);
        var camera = context.worldState().cameraRenderState;
        float y = (float) (module.plateY.get() - camera.pos.y);
        int accent = ScrimmyClient.THEME.accent.get() & 0xffffff;
        for (Plate plate : module.plates()) {
            float x = (float) (plate.x() - camera.pos.x);
            float z = (float) (plate.z() - camera.pos.z);
            float east = x + CHUNK_WIDTH, south = z + CHUNK_WIDTH;
            if (!frustum.testAab(x, y - .05f, z, east, y + .05f, south)) continue;

            int fill = 0x30000000 | accent, outline = 0xb0000000 | accent;
            geometry.vertex(x, y, z, fill, 0, 0, 0, 0, 0);
            geometry.vertex(east, y, z, fill, 0, 0, 0, 0, 0);
            geometry.vertex(east, y, south, fill, 0, 0, 0, 0, 0);
            geometry.vertex(x, y, south, fill, 0, 0, 0, 0, 0);
            geometry.line(x, y, z, east, y, z, outline, 1.5f);
            geometry.line(east, y, z, east, y, south, outline, 1.5f);
            geometry.line(east, y, south, x, y, south, outline, 1.5f);
            geometry.line(x, y, south, x, y, z, outline, 1.5f);

            labels[labelCount++] = new Label(plate.label(), x + CHUNK_WIDTH / 2, y + .02f, z + CHUNK_WIDTH / 2);
        }
    }

    public void draw(WorldRenderContext context) {
        Minecraft mc = Minecraft.getInstance();
        if (!visible(mc)) return;
        geometry.draw(context);
        if (mc.options.hideGui || labelCount == 0) return;

        Font font = mc.font;
        for (int i = 0; i < labelCount; i++) {
            Label label = labels[i];
            Component title = Component.literal(label.text()).withStyle(ChatFormatting.BOLD);
            FormattedCharSequence text = title.getVisualOrderText();
            int width = font.width(text);
            float scale = Math.min(.25f, 14f / Math.max(1, width));
            textTransform.translation(label.x(), label.y(), label.z())
                    .rotateX((float) (Math.PI / 2)).scale(scale, scale, 1);
            font.drawInBatch(text, -width / 2f, -font.lineHeight / 2f, 0xfff0f6ff, true,
                    textTransform, textBuffers, Font.DisplayMode.SEE_THROUGH, 0, LightTexture.FULL_BRIGHT);
        }
        textBuffers.endBatch();
    }

    @Override public void close() {
        clear();
        geometry.close();
        if (textVertices != null) textVertices.close();
    }
}
