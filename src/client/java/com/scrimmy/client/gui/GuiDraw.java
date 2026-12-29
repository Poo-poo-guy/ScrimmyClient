package com.scrimmy.client.gui;

import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.animation.AnimationClock;
import com.scrimmy.client.animation.AnimationStyle;
import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.theme.GlassStyle;
import com.scrimmy.client.theme.Theme;
import com.scrimmy.client.util.GuiTransform;
import net.minecraft.client.gui.GuiGraphics;

/** Drawing, hit testing and motion shared by the panels and their settings. */
final class GuiDraw {
    static final int TEXT = GlassStyle.TEXT, MUTED = GlassStyle.MUTED;
    final Theme theme;
    GuiTransform transform;
    float opacity = 1, dt;
    int accent;

    GuiDraw(Theme theme) { this.theme = theme; }

    float motion(Animation animation, double target) {
        if (!theme.animations.get()) { animation.snap(target); return animation.value(); }
        var style = AnimationStyle.get(theme.animation.get());
        return animation.spring(target, dt * theme.animationSpeed.get(), style.frequency(), style.damping());
    }
    /** Hover only: easing on to a pressed value would pass through zero and blink the highlight. */
    float hover(Animation animation, boolean hovered) {
        return GlassStyle.rowState(animation, hovered, false);
    }

    /** Theme corner preference applied to a surface that is designed with the given radius. */
    int corner(int designed) {
        int preference = theme.radius.get().intValue();
        return preference == 0 ? 0 : Math.max(2, Math.round(designed * Math.min(1.5f, preference / 8f)));
    }

    boolean hovered(GuiGraphics g, float mx, float my, int x, int y, int w, int h) {
        return inside(mx, my, x, y, w, h) && g.containsPointInScissor(
                (int) (mx * transform.scale()), (int) (my * transform.scale()));
    }
    static boolean inside(float x, float y, float left, float top, float width, float height) {
        return x >= left && y >= top && x < left + width && y < top + height;
    }

    GuiTransform.Track track(float x, float width) {
        return new GuiTransform.Track(x * transform.scale(), width * transform.scale());
    }
    int fade(int color) { return GlassStyle.alpha(color, opacity); }

    void rounded(GuiGraphics g, int x, int y, int w, int h, int radius, int color) {
        if (w > 0 && h > 0) RoundedRenderer.rounded(g, x, y, w, h, radius, fade(color));
    }
    /** Like rounded, but positioned between pixels so moving knobs and pills do not step. */
    void smooth(GuiGraphics g, float x, float y, float w, int h, int radius, int color) {
        int width = Math.max(1, (int) Math.ceil(w));
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(w / width, 1);
        rounded(g, 0, 0, width, h, radius, color);
        g.pose().popMatrix();
    }
    void text(GuiGraphics g, String value, int x, int y, int color) {
        int drawn = fade(GlassStyle.readableText(color));
        if (drawn >>> 24 > 3) ClientFonts.draw(g, value, x, y, drawn);
    }
    /** Text drawn in exactly this color, for dark labels on an accent fill. */
    void ink(GuiGraphics g, String value, int x, int y, int color) {
        int drawn = fade(color);
        if (drawn >>> 24 > 3) ClientFonts.draw(g, value, x, y, drawn);
    }
    void clipped(GuiGraphics g, String value, int x, int y, int maxWidth, int color) {
        if (maxWidth <= 0) return;
        g.enableScissor(x, y - 3, x + maxWidth, y + 12);
        text(g, value, x, y, color);
        g.disableScissor();
    }
    /** A label squeezed slightly before it is cut off, so long setting names stay readable. */
    void fit(GuiGraphics g, String value, int x, int y, int maxWidth, int color) {
        int width = ClientFonts.width(value);
        if (width <= maxWidth || maxWidth <= 0) { clipped(g, value, x, y, maxWidth, color); return; }
        float scale = Math.max(.82f, maxWidth / (float) width);
        g.pose().pushMatrix();
        g.pose().translate(x, y + 4);
        g.pose().scale(scale, scale);
        clipped(g, value, 0, -4, (int) (maxWidth / scale), color);
        g.pose().popMatrix();
    }
    /** A chevron that points down at turn 0 and up at turn 1. */
    void chevron(GuiGraphics g, float x, float y, float turn, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().rotate((float) Math.PI * turn);
        g.pose().scale(.25f, .25f);
        for (int side = -1; side <= 1; side += 2) {
            g.pose().pushMatrix();
            g.pose().translate(side * 5, 0);
            g.pose().rotate((float) Math.PI / 4 * -side);
            rounded(g, -9, -2, 18, 5, 2, color);
            g.pose().popMatrix();
        }
        g.pose().popMatrix();
    }
    void toggle(GuiGraphics g, int x, int y, float state) {
        rounded(g, x, y, 22, 12, 6, blend(0x38ffffff, accent, Math.clamp(state, 0, 1)));
        smooth(g, x + 2 + 10 * state, y + 2, 8, 8, 4, GlassStyle.KNOB);
    }
    static int blend(int a, int b, float f) {
        int result = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int value = (int) (((a >>> shift) & 255) * (1 - f) + ((b >>> shift) & 255) * f);
            result |= value << shift;
        }
        return result;
    }
    void frame() {
        dt = (float) AnimationClock.UI.delta();
        accent = theme.colors.displayed();
    }
}
