package com.scrimmy.client.luckyroll;

import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.animation.AnimationClock;
import com.scrimmy.client.hud.HudLayout;
import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.PanelBlur;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.theme.GlassStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;

public final class LuckyRollGuide {
    private static final int WIDTH = 104, HEIGHT = 24;
    private final HudLayout.Bounds bounds = new HudLayout.Bounds();
    private final PanelBlur blur = new PanelBlur();
    private final RoundedRenderer.ReusablePanel panel = new RoundedRenderer.ReusablePanel();
    private final RoundedRenderer.ReusablePanel stem = new RoundedRenderer.ReusablePanel();
    private final RoundedRenderer.ReusablePanel left = new RoundedRenderer.ReusablePanel(), right = new RoundedRenderer.ReusablePanel();
    private final Animation angle = new Animation(), reveal = new Animation();
    private HudLayout.Element placement;
    private ClientFonts.RetainedLabel label;
    private ScreenRectangle viewport;
    private int shownDistance = -1, fontRevision = -1;
    private boolean aimed;

    public void initialize() {
        placement = HudLayout.register("lucky_roll", "LuckyRoll guide", LuckyRollGuide::defaultBounds);
    }

    private static void defaultBounds(HudLayout.Bounds bounds, int sw, int sh) {
        float scale = Math.min(1, Math.min(sw / (float) WIDTH, sh / (float) HEIGHT));
        float width = WIDTH * scale, height = HEIGHT * scale;
        bounds.set(HudLayout.clampOrigin(12, width, sw), HudLayout.clampOrigin(70, height, sh), width, height);
    }

    public void prepare(Minecraft client, double distance) {
        if (client.font == null || client.getOverlay() != null) return;
        int width = client.getWindow().getGuiScaledWidth(), height = client.getWindow().getGuiScaledHeight();
        if (viewport == null || viewport.width() != width || viewport.height() != height) {
            viewport = new ScreenRectangle(0, 0, width, height);
        }
        int blocks = (int) Math.round(distance), revision = ClientFonts.revision();
        if (blocks != shownDistance || revision != fontRevision) {
            label = ClientFonts.retain(blocks + " blocks", true);
            shownDistance = blocks;
            fontRevision = revision;
        }
    }

    public void clear() {
        label = null;
        shownDistance = -1;
        aimed = false;
        reveal.snap(0);
        blur.close();
    }

    public void render(GuiGraphics g, Minecraft client, LuckyRollTarget target) {
        int sw = g.guiWidth(), sh = g.guiHeight();
        if (label == null || viewport.width() != sw || viewport.height() != sh || client.options.hideGui
                || client.getOverlay() != null) return;
        HudLayout.Bounds position;
        if (placement.customized()) position = placement.place(sw, sh, WIDTH, HEIGHT);
        else {
            defaultBounds(bounds, sw, sh);
            position = bounds;
        }
        float scale = Math.min(position.width / WIDTH, position.height / HEIGHT);
        double bearing = LuckyRollTarget.bearing(target.x() - client.player.getX(), target.z() - client.player.getZ());
        double desired = bearing - Math.toRadians(client.player.getYRot() + 180);
        if (!aimed) { angle.snap(desired); aimed = true; }
        double dt = AnimationClock.UI.delta();
        double nearest = angle.value() + Math.IEEEremainder(desired - angle.value(), 2 * Math.PI);
        float rotation = angle.spring(nearest, dt, 24, 1);
        float opacity = Math.clamp(reveal.spring(1, dt, 20, 1), 0, 1);
        int color = target.rarity().color == 0 ? GlassStyle.readableText(GlassStyle.accent()) : target.rarity().color;
        int radius = GlassStyle.radius(GlassStyle.MEDIUM);

        blur.capture(client);
        g.nextStratum();
        g.pose().pushMatrix().translate(position.x + position.width / 2, position.y).scale(scale, scale);
        panel.surface(g, WIDTH, HEIGHT, radius, opacity, viewport, blur.texture());
        g.nextStratum();
        arrow(g, rotation, GlassStyle.alpha(color, opacity));
        float textX = -WIDTH / 2f + 30;
        float fit = Math.min(1, (WIDTH - 36) / Math.max(1, label.width()));
        g.pose().translate(textX, 7).scale(fit, fit);
        label.draw(g, 0, 0, GlassStyle.alpha(GlassStyle.TEXT, opacity), viewport);
        g.pose().popMatrix();
    }

    private void arrow(GuiGraphics g, float rotation, int color) {
        g.pose().pushMatrix().translate(-WIDTH / 2f + 15, HEIGHT / 2f).rotate(rotation);
        g.pose().translate(0, -6);
        stem.fill(g, 2, 12, 1, color, viewport);
        g.pose().pushMatrix().rotate(.75f);
        left.fill(g, 2, 7, 1, color, viewport);
        g.pose().popMatrix();
        g.pose().rotate(-.75f);
        right.fill(g, 2, 7, 1, color, viewport);
        g.pose().popMatrix();
    }
}
