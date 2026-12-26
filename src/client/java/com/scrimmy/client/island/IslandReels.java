package com.scrimmy.client.island;

import com.scrimmy.client.animation.Easing;
import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.theme.GlassStyle;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;

/** Retained, independently timed text reels for an Island progress message. */
public final class IslandReels {
    private static final double INTRO = .22;
    private static final int GAP = 14;
    private final double start, duration;
    private final Reel[] reels;
    private ClientFonts.RetainedLabel[][] labels;
    private int fontRevision = -1;

    public record Reel(String[] entries, double stopTime) {}

    public IslandReels(double start, double duration, Reel... reels) {
        this.start = start;
        this.duration = duration;
        this.reels = reels;
    }

    void prepare(int revision) {
        if (fontRevision == revision) return;
        labels = new ClientFonts.RetainedLabel[reels.length][];
        for (int i = 0; i < reels.length; i++) {
            String[] entries = reels[i].entries();
            labels[i] = new ClientFonts.RetainedLabel[entries.length];
            for (int j = 0; j < entries.length; j++) labels[i][j] = ClientFonts.retain(entries[j], false);
        }
        fontRevision = revision;
    }

    float progress(double now) { return (float) Math.clamp((now - start) / duration, 0, 1); }

    float width() {
        float width = GAP * (labels.length - 1);
        for (var reel : labels) width += reelWidth(reel);
        return width;
    }

    private static float reelWidth(ClientFonts.RetainedLabel[] reel) {
        float width = 0;
        for (var label : reel) width = Math.max(width, label.width());
        return width;
    }

    void draw(GuiGraphics g, float y, float opacity, double now, ScreenRectangle viewport) {
        draw(g, y, 6, opacity, now, viewport);
    }

    /** Travel is how far a label moves before the next one takes its place. */
    void draw(GuiGraphics g, float y, float travel, float opacity, double now, ScreenRectangle viewport) {
        float x = 0;
        for (int i = 0; i < reels.length; i++) {
            var reel = labels[i];
            int last = reel.length - 1;
            double t = Math.clamp((now - start - INTRO) / (reels[i].stopTime() - INTRO), 0, 1);
            double position = last * (.72 * Easing.OUT_CUBIC.apply(t) + .28 * t);
            int index = Math.min(last, (int) position);
            float offset = (float) (position - index);
            reel[index].draw(g, x, y - travel * offset, GlassStyle.alpha(GlassStyle.TEXT, opacity * (1 - offset)), viewport);
            if (index < last && offset > 0) {
                reel[index + 1].draw(g, x, y + travel * (1 - offset), GlassStyle.alpha(GlassStyle.TEXT, opacity * offset), viewport);
            }
            x += reelWidth(reel) + GAP;
        }
    }
}
