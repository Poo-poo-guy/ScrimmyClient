package com.scrimmy.client.render;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.module.basefinding.ActivityInspector;
import com.scrimmy.client.module.basefinding.ActivityInspector.Plate;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector4f;

public final class ActivityInspectorRenderer implements AutoCloseable {
    public static final int MAX_PLATES = 128;
    private static final float CHUNK_WIDTH = 16;
    private final ActivityInspector module;
    private final WorldOverlayRenderer geometry = new WorldOverlayRenderer("Scrimmy ActivityInspector");
    private final Matrix4f projection = new Matrix4f();
    private final FrustumIntersection frustum = new FrustumIntersection();
    private final Vector4f center = new Vector4f();
    private final Plate[] projected = new Plate[MAX_PLATES];
    private final float[] screenX = new float[MAX_PLATES], screenY = new float[MAX_PLATES];
    private final int[] left = new int[MAX_PLATES], top = new int[MAX_PLATES];
    private final int[] right = new int[MAX_PLATES], bottom = new int[MAX_PLATES];
    private int labelCount;

    public ActivityInspectorRenderer(ActivityInspector module) { this.module = module; }

    public void initialize() {
        geometry.reserve(MAX_PLATES * 20);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("scrimmyclient", "activity_inspector"),
                (graphics, delta) -> drawLabels(graphics));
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
        float y = (float) (mc.player.getY() - 1 - camera.pos.y);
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

            center.set(x + CHUNK_WIDTH / 2, y, z + CHUNK_WIDTH / 2, 1);
            projection.transform(center);
            if (center.w <= .01f || Math.abs(center.x) >= center.w || Math.abs(center.y) >= center.w) continue;
            screenX[labelCount] = center.x / center.w;
            screenY[labelCount] = center.y / center.w;
            projected[labelCount++] = plate;
        }
    }

    public void draw(WorldRenderContext context) {
        if (visible(Minecraft.getInstance())) geometry.draw(context);
    }

    private void drawLabels(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (!visible(mc) || mc.options.hideGui) return;
        int placed = 0;
        for (int i = 0; i < labelCount; i++) {
            Plate plate = projected[i];
            int x = Math.round((screenX[i] + 1) * graphics.guiWidth() / 2);
            int y = Math.round((1 - screenY[i]) * graphics.guiHeight() / 2) - mc.font.lineHeight / 2;
            int l = x - plate.labelWidth() / 2 - 4, t = y - 3;
            int r = l + plate.labelWidth() + 8, b = y + mc.font.lineHeight + 3;
            if (l < 0 || t < 0 || r > graphics.guiWidth() || b > graphics.guiHeight()) continue;
            boolean overlaps = false;
            for (int j = 0; j < placed; j++) {
                if (l < right[j] && r > left[j] && t < bottom[j] && b > top[j]) {
                    overlaps = true;
                    break;
                }
            }
            if (overlaps) continue;
            left[placed] = l;
            right[placed] = r;
            top[placed] = t;
            bottom[placed++] = b;
            graphics.fill(l, t, r, b, 0xdc101820);
            graphics.drawString(mc.font, plate.label(), l + 4, y, 0xfff0f6ff, false);
        }
    }

    @Override public void close() {
        clear();
        geometry.close();
    }
}
