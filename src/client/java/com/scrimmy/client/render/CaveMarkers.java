package com.scrimmy.client.render;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.animation.AnimationClock;
import com.scrimmy.client.cave.CaveAnalysis;
import com.scrimmy.client.module.basefinding.CaveAnalyzer;
import com.scrimmy.client.trail.TrailMath;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

/** Retained HUD markers. The render callbacks update scalar animation state and submit reusable shapes. */
public final class CaveMarkers {
    private static final double FADE_OUT = .008;
    private final CaveAnalyzer module;
    private final Marker[] markers = new Marker[CaveAnalyzer.MARKER_LIMIT];
    private final Matrix4f projection = new Matrix4f();
    private final Vector4f clip = new Vector4f();
    private final PanelBlur blur = new PanelBlur();
    private ScreenRectangle viewport;
    private List<CaveAnalysis.Candidate> pending = List.of();
    private int nextPending, projected;

    private static final class Marker {
        final RoundedRenderer.ReusablePanel panel = new RoundedRenderer.ReusablePanel();
        ClientFonts.RetainedLabel caption, distanceLabel;
        boolean occupied, wanted, projected;
        long point;
        int blocks = -1, fontRevision = -1;
        double x, y, z, alpha, opacity;
        float screenX, screenY;
    }

    public CaveMarkers(CaveAnalyzer module) {
        this.module = module;
        for (int i = 0; i < markers.length; i++) markers[i] = new Marker();
    }

    public void initialize() {
        WorldRenderEvents.END_EXTRACTION.register(this::project);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("scrimmyclient", "cave_analyzer"),
                (graphics, delta) -> draw(graphics));
    }

    public void clear() {
        retire();
        projected = 0;
        for (Marker marker : markers) {
            marker.occupied = marker.projected = false;
            marker.alpha = 0;
        }
        blur.close();
    }

    public void retire() {
        pending = List.of();
        nextPending = 0;
        for (Marker marker : markers) marker.wanted = false;
    }

    public int anchorMask() {
        int mask = 0;
        for (int i = 0; i < markers.length; i++) if (markers[i].occupied) mask |= 1 << i;
        return mask;
    }

    public long[] anchors() {
        long[] anchors = new long[markers.length];
        for (int i = 0; i < markers.length; i++) anchors[i] = markers[i].point;
        return anchors;
    }

    public void select(List<CaveAnalysis.Candidate> candidates, long[] anchors) {
        retire();
        List<CaveAnalysis.Candidate> unmatched = new ArrayList<>();
        for (var candidate : candidates) {
            int slot = matchingSlot(candidate, anchors);
            if (slot < 0) unmatched.add(candidate);
            else {
                markers[slot].point = candidate.point();
                markers[slot].wanted = true;
            }
        }
        pending = unmatched;
    }

    private int matchingSlot(CaveAnalysis.Candidate candidate, long[] anchors) {
        int best = -1;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (int i = 0; i < markers.length; i++) {
            Marker marker = markers[i];
            if (!marker.occupied || marker.wanted || marker.point != anchors[i] ||
                    (candidate.matches() & 1 << i) == 0) continue;
            double distance = TrailMath.distance(marker.point, candidate.point());
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }

    public void tick(Minecraft mc, boolean mayReplace) {
        int width = mc.getWindow().getGuiScaledWidth(), height = mc.getWindow().getGuiScaledHeight();
        if (viewport == null || viewport.width() != width || viewport.height() != height)
            viewport = new ScreenRectangle(0, 0, width, height);
        int occupied = 0;
        for (Marker marker : markers) {
            if (!marker.wanted && marker.alpha < FADE_OUT) marker.occupied = false;
            if (marker.occupied) occupied++;
        }
        int revision = ClientFonts.revision();
        for (Marker marker : markers) {
            // Preserve the slot identities captured by an in-flight analysis.
            if (mayReplace && !marker.occupied && nextPending < pending.size() && occupied < module.maxMarkers.get().intValue()) {
                marker.point = pending.get(nextPending++).point();
                marker.x = TrailMath.x(marker.point) + .5;
                marker.y = TrailMath.y(marker.point) + .5;
                marker.z = TrailMath.z(marker.point) + .5;
                marker.occupied = marker.wanted = true;
                marker.alpha = 0;
                occupied++;
            }
            if (!marker.occupied) continue;
            int blocks = -1;
            if (module.showDistance.get()) {
                double dx = marker.x - mc.player.getX(), dy = marker.y - mc.player.getEyeY(), dz = marker.z - mc.player.getZ();
                blocks = (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
            }
            if (marker.fontRevision != revision) marker.caption = ClientFonts.retain("Cave", true);
            if (marker.blocks != blocks || marker.fontRevision != revision) {
                marker.blocks = blocks;
                marker.distanceLabel = blocks < 0 ? null : ClientFonts.retain(blocks + " blocks", false);
            }
            marker.fontRevision = revision;
        }
    }

    private void project(WorldExtractionContext context) {
        projected = 0;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.level != module.world() || viewport == null) return;
        var camera = context.worldState().cameraRenderState;
        projection.set(context.cullProjectionMatrix()).mul(context.viewMatrix());
        double dt = Math.min(.1, AnimationClock.UI.delta()) * ScrimmyClient.THEME.animationSpeed.get();
        double blend = -Math.expm1(-10 * dt), move = -Math.expm1(-7 * dt);
        double range = Math.max(128, (module.scanRange.get() + 1) * 24);
        for (Marker marker : markers) {
            marker.projected = false;
            if (!marker.occupied) continue;
            marker.alpha += ((marker.wanted && module.enabled() ? 1 : 0) - marker.alpha) * blend;
            if (marker.alpha < FADE_OUT) continue;
            marker.x += (TrailMath.x(marker.point) + .5 - marker.x) * move;
            marker.y += (TrailMath.y(marker.point) + .5 - marker.y) * move;
            marker.z += (TrailMath.z(marker.point) + .5 - marker.z) * move;
            double dx = marker.x - camera.pos.x, dy = marker.y - camera.pos.y, dz = marker.z - camera.pos.z;
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double fade = TrailMath.fade(distance, range, .5) * Math.clamp((distance - 1) / 4, 0, 1);
            marker.opacity = smooth(marker.alpha) * smooth(fade);
            if (marker.opacity < FADE_OUT) continue;
            clip.set((float) dx, (float) dy, (float) dz, 1);
            projection.transform(clip);
            if (clip.w <= .01f) continue;
            float sx = clip.x / clip.w, sy = clip.y / clip.w;
            double edge = Math.clamp((1 - Math.max(Math.abs(sx), Math.abs(sy))) * 8, 0, 1);
            marker.opacity *= smooth(edge);
            if (marker.opacity < FADE_OUT) continue;
            marker.screenX = (sx + 1) * viewport.width() / 2f;
            marker.screenY = (1 - sy) * viewport.height() / 2f + (float) ((1 - marker.alpha) * 5);
            marker.projected = true;
            projected++;
        }
    }

    private void draw(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (projected == 0 || mc.level == null || mc.level != module.world() || mc.options.hideGui ||
                viewport.width() != graphics.guiWidth() || viewport.height() != graphics.guiHeight()) return;
        int accent = module.color();
        if (accent >>> 24 == 0) return;
        int strength = ScrimmyClient.THEME.blur.get().intValue();
        if (strength > 0 && mc.screen == null) blur.capture(mc, strength);
        else blur.close();
        int fill = ThemeSurfaces.fill(), radius = Math.min(9, ScrimmyClient.THEME.radius.get().intValue());
        int drawn = 0, limit = module.maxMarkers.get().intValue();
        for (Marker marker : markers) {
            if (!marker.projected || marker.caption == null) continue;
            if (drawn++ >= limit) break;
            ClientFonts.RetainedLabel distance = module.showDistance.get() ? marker.distanceLabel : null;
            float captionWidth = marker.caption.width(), textWidth = captionWidth + (distance == null ? 0 : 7 + distance.width());
            int width = (int) Math.ceil(textWidth) + 16;
            double opacity = marker.opacity * (accent >>> 24) / 255;
            graphics.pose().pushMatrix();
            graphics.pose().translate(marker.screenX, marker.screenY - 9);
            marker.panel.draw(graphics, width, 18, radius, alpha(fill, opacity),
                    alpha(accent | 0xff000000, opacity * .55), alpha(0x50000000, opacity), viewport, blur.texture());
            marker.caption.draw(graphics, -textWidth / 2, 4, alpha(accent | 0xff000000, opacity), viewport);
            if (distance != null) distance.draw(graphics, -textWidth / 2 + captionWidth + 7, 4, alpha(0xffeaf3ff, opacity), viewport);
            graphics.pose().popMatrix();
        }
    }

    private static double smooth(double value) { return value * value * (3 - 2 * value); }

    private static int alpha(int color, double opacity) {
        return (int) ((color >>> 24) * opacity) << 24 | (color & 0xffffff);
    }
}
