package com.scrimmy.client.render;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.basefinding.ActivityPlateHistory;
import com.scrimmy.client.module.basefinding.ActivityInspector;
import com.scrimmy.client.module.basefinding.ActivityInspector.Plate;
import com.scrimmy.client.module.basefinding.ActivityInspector.PlateText;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;

public final class ActivityInspectorRenderer implements AutoCloseable {
    private static final int MAX_PLATES = ActivityPlateHistory.MAX_VISIBLE;
    private static final float CHUNK_WIDTH = 16;
    private final ActivityInspector module;
    private final WorldOverlayRenderer geometry = new WorldOverlayRenderer("Scrimmy ActivityInspector");
    private final Matrix4f projection = new Matrix4f();
    private final FrustumIntersection frustum = new FrustumIntersection();
    private final Matrix4f textTransform = new Matrix4f();
    private final Plate[] labels = new Plate[MAX_PLATES];
    private final float[] labelX = new float[MAX_PLATES], labelZ = new float[MAX_PLATES], alpha = new float[MAX_PLATES];
    private float labelY;
    private ByteBufferBuilder textVertices;
    private MultiBufferSource.BufferSource textBuffers;
    private int labelCount;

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
        var plates = module.plates();
        long now = System.nanoTime();
        labelY = y + .02f;
        for (int i = 0; i < plates.size(); i++) {
            Plate plate = plates.get(i);
            float opacity = ActivityPlateHistory.Display.opacity(now, plate.fadeAt());
            if (plate.age() != null) opacity *= .70f;
            if (opacity <= 0) continue;
            float x = (float) (plate.x() - camera.pos.x);
            float z = (float) (plate.z() - camera.pos.z);
            float east = x + CHUNK_WIDTH, south = z + CHUNK_WIDTH;
            if (!frustum.testAab(x, y - .05f, z, east, y + .05f, south)) continue;

            int fill = tint(0x30000000 | accent, opacity), outline = tint(0xb0000000 | accent, opacity);
            geometry.vertex(x, y, z, fill, 0, 0, 0, 0, 0);
            geometry.vertex(east, y, z, fill, 0, 0, 0, 0, 0);
            geometry.vertex(east, y, south, fill, 0, 0, 0, 0, 0);
            geometry.vertex(x, y, south, fill, 0, 0, 0, 0, 0);
            geometry.line(x, y, z, east, y, z, outline, 1.5f);
            geometry.line(east, y, z, east, y, south, outline, 1.5f);
            geometry.line(east, y, south, x, y, south, outline, 1.5f);
            geometry.line(x, y, south, x, y, z, outline, 1.5f);

            labels[labelCount] = plate;
            labelX[labelCount] = x + CHUNK_WIDTH / 2;
            labelZ[labelCount] = z + CHUNK_WIDTH / 2;
            alpha[labelCount++] = opacity;
        }
    }

    public void draw(WorldRenderContext context) {
        Minecraft mc = Minecraft.getInstance();
        if (!visible(mc)) return;
        geometry.draw(context);
        if (mc.options.hideGui || labelCount == 0) return;

        Font font = mc.font;
        for (int i = 0; i < labelCount; i++) {
            Plate plate = labels[i];
            drawText(font, plate.title(), i, 0, .25f, tint(0xfff0f6ff, alpha[i]));
            if (plate.age() != null) {
                drawText(font, plate.age(), i, 2.2f, .16f, tint(0xffd0dbe7, alpha[i]));
            }
        }
        textBuffers.endBatch();
    }

    private void drawText(Font font, PlateText text, int i, float offset, float preferredScale, int color) {
        if (color >>> 24 < 4) return;
        float scale = Math.min(preferredScale, 14f / Math.max(1, text.width()));
        textTransform.translation(labelX[i], labelY, labelZ[i] + offset)
                .rotateX((float) (Math.PI / 2)).scale(scale, scale, 1);
        font.drawInBatch(text.text(), -text.width() / 2f, -font.lineHeight / 2f, color, true,
                textTransform, textBuffers, Font.DisplayMode.SEE_THROUGH, 0, LightTexture.FULL_BRIGHT);
    }

    private static int tint(int color, float opacity) {
        return (color & 0xffffff) | (Math.round((color >>> 24) * opacity) << 24);
    }

    @Override public void close() {
        clear();
        geometry.close();
        if (textVertices != null) textVertices.close();
    }
}
