package com.scrimmy.client.island;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.animation.AnimationClock;
import com.scrimmy.client.gui.HudEditorScreen;
import com.scrimmy.client.module.visual.Island;
import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.PanelBlur;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.theme.GlassStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;

/** Single-line Island presentation. Content is retained until an event or its layout changes. */
public final class SlimIslandRenderer {
    private static final int IDLE_WIDTH = 36, IDLE_HEIGHT = 8, ACTIVE_HEIGHT = 15;
    private static final int COMPACT_WIDTH = 160, FIT_WIDTH = 320;
    private static final int PADDING = 8, DOT_SPACE = 10, TEXT_GAP = 6, TEXT_HEIGHT = 10;

    private final Island module;
    private final PanelBlur blur = new PanelBlur();
    private final RoundedRenderer.ReusablePanel panel = new RoundedRenderer.ReusablePanel();
    private final RoundedRenderer.ReusablePanel accentLine = new RoundedRenderer.ReusablePanel();
    private final RoundedRenderer.ReusablePanel progressTrack = new RoundedRenderer.ReusablePanel();
    private final Animation width = new Animation(IDLE_WIDTH), height = new Animation(IDLE_HEIGHT);
    private final Animation visibility = new Animation(), notice = new Animation();
    private final Animation mix = new Animation(1);
    private ScreenRectangle viewport;
    private int fontRevision = -1, layoutWidth;
    private double shownAt;
    private IslandQueue.Message shown;
    private Content current, previous;

    public SlimIslandRenderer(Island module) { this.module = module; }

    public void clear() {
        shown = null;
        current = previous = null;
        width.snap(IDLE_WIDTH);
        height.snap(IDLE_HEIGHT);
        visibility.snap(0);
        notice.snap(0);
        mix.snap(1);
        blur.close();
    }

    public void prepare() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.font == null || mc.getWindow() == null || mc.getOverlay() != null) return;
        prepare(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
    }

    private void prepare(int sw, int sh) {
        if (viewport == null || viewport.width() != sw || viewport.height() != sh)
            viewport = new ScreenRectangle(0, 0, sw, sh);
        int limit = widthLimit(sw, scale(sh));
        int revision = ClientFonts.revision();
        boolean reflow = limit != layoutWidth || revision != fontRevision;
        layoutWidth = limit;
        fontRevision = revision;

        IslandQueue.Message message = module.queue.active;
        if (message == null) {
            shown = null;
            if (reflow && current != null) {
                current = current.reflow(limit);
                previous = null;
                mix.snap(1);
            }
            return;
        }

        double now = System.nanoTime() * 1e-9;
        boolean newMessage = shown != message;
        if (newMessage) shownAt = now;
        boolean hint = message.extras != null && message.extras.hintVisible()
                && (message.detail.isBlank() || now - shownAt >= 1.65);
        String subtitle = hint ? message.extras.hint() : message.detail;
        boolean changed = newMessage || current == null || !current.matches(message, subtitle, hint);
        if (changed || reflow) {
            if (reflow || notice.value() < .005f) previous = null;
            else if (changed && (previous == null || mix.value() >= .5f)) previous = current;
            current = new Content(message.title, subtitle, message.type, message.tint, hint, limit);
            if (changed) mix.snap(0);
            else mix.snap(1);
        }
        shown = message;
    }

    public void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (!module.enabled() || mc.options.hideGui || mc.getOverlay() != null
                || (!module.screens.get() && mc.screen != null && !(mc.screen instanceof HudEditorScreen))) return;
        int sw = g.guiWidth(), sh = g.guiHeight();
        if (viewport == null || viewport.width() != sw || viewport.height() != sh || fontRevision != ClientFonts.revision())
            prepare(sw, sh);

        float scale = scale(sh);
        int limit = widthLimit(sw, scale);
        if (limit < 8) return;
        boolean active = shown != null && shown == module.queue.active && current != null;
        double dt = AnimationClock.UI.delta() * module.slimSpeed.get();
        float opacity = animate(visibility, active || !module.slimHideIdle.get() ? 1 : 0, dt, 22);
        float messageOpacity = animate(notice, active ? 1 : 0, dt, 22);
        float blend = animate(mix, 1, dt, 26);
        if (blend >= .999f) previous = null;
        float targetWidth = active ? current.rowWidth + 2 * PADDING : IDLE_WIDTH;
        int w = Math.min(limit, Math.round(animate(width, Math.min(targetWidth, limit), dt, 20)));
        int h = Math.round(animate(height, active ? ACTIVE_HEIGHT : IDLE_HEIGHT, dt, 20));
        if (opacity < .005f) return;

        int r = Math.round(h * (.20f + .003f * module.slimRoundness.get().floatValue()));
        int override = module.slimAccent.get();
        int accent = override >>> 24 == 0 ? GlassStyle.accent() : override;
        float y = Math.min(module.slimOffset.get().floatValue(), Math.max(0, sh - h * scale - 2));
        blur.capture(mc);
        g.nextStratum();
        g.pose().pushMatrix().translate(sw / 2f, y).scale(scale, scale);
        panel.surface(g, w, h, r, opacity, ScrimmyClient.THEME.opacity.get(), .42f, viewport, blur.texture());
        g.nextStratum();
        if (current != null) {
            if (previous != null) drawContent(g, previous, w, h, accent, opacity * messageOpacity * (1 - blend));
            float drawn = drawContent(g, current, w, h, accent, opacity * messageOpacity * blend);
            if (active && shown.extras != null && drawn > .35f) {
                shown.extras.shown();
                if (current.hint && current.subtitle != null) shown.extras.hintShown();
            }
        }
        drawAccent(g, w, h, accent, opacity, messageOpacity, active);
        g.pose().popMatrix();
    }

    private float drawContent(GuiGraphics g, Content content, int w, int h, int accent, float opacity) {
        if (opacity < .005f) return 0;
        float rowWidth = content.rowWidth;
        // Keep both rows within the inset of the animated glass during a cross-fade.
        float fit = Math.clamp(Math.min((w - 2f * PADDING) / rowWidth, (h - 3f) / TEXT_HEIGHT), 0, 1);
        opacity *= Math.clamp((fit - .56f) / .32f, 0, 1);
        if (opacity < .005f) return 0;
        float x = -rowWidth * fit / 2;
        g.pose().pushMatrix().translate(x, (h - TEXT_HEIGHT * fit) / 2f).scale(fit, fit);
        g.pose().pushMatrix().translate(2, 3);
        content.dot.fill(g, 4, 4, 2, GlassStyle.alpha(content.dotColor(accent), opacity), viewport);
        g.pose().popMatrix();
        content.title.draw(g, DOT_SPACE, 0, GlassStyle.alpha(GlassStyle.TEXT, opacity), viewport);
        if (content.subtitle != null) {
            content.subtitle.draw(g, DOT_SPACE + content.titleWidth + TEXT_GAP, 0,
                    GlassStyle.alpha(GlassStyle.MUTED, opacity), viewport);
        }
        g.pose().popMatrix();
        return opacity;
    }

    private void drawAccent(GuiGraphics g, int w, int h, int accent, float opacity, float notice, boolean active) {
        int span = Math.max(0, w - 2 * PADDING);
        if (active && shown.type == IslandQueue.Type.PROGRESS && span > 0) {
            float progress = shown.reels == null ? shown.progress : shown.reels.progress(System.nanoTime() * 1e-9);
            line(g, progressTrack, 0, h - 2, span, GlassStyle.alpha(GlassStyle.MUTED, .24f * opacity * notice));
            int amount = Math.round(span * progress);
            line(g, accentLine, (amount - span) / 2f, h - 2, amount, GlassStyle.alpha(accent, opacity * notice));
        } else {
            line(g, accentLine, 0, (h - 1) / 2f + notice * (h / 2f - 1.5f),
                    Math.min(12, span), GlassStyle.alpha(accent, opacity * (.58f - notice * .22f)));
        }
    }

    private void line(GuiGraphics g, RoundedRenderer.ReusablePanel shape, float x, float y, int w, int color) {
        g.pose().pushMatrix().translate(x, y);
        shape.fill(g, w, 1, 0, color, viewport);
        g.pose().popMatrix();
    }

    private float scale(int sh) {
        return Math.min(module.scale.get().floatValue(), Math.max(.25f, (sh - 4f) / ACTIVE_HEIGHT));
    }

    private int widthLimit(int sw, float scale) {
        int cap = "Compact".equals(module.slimWidth.get()) ? COMPACT_WIDTH : FIT_WIDTH;
        return Math.clamp((int) ((sw - 12) / scale), 0, cap);
    }

    private static float animate(Animation animation, float target, double dt, double frequency) {
        if (!ScrimmyClient.THEME.animations.get()) animation.snap(target);
        return animation.spring(target, dt, frequency, 1);
    }

    private static final class Content {
        final String rawTitle, rawSubtitle;
        final IslandQueue.Type type;
        final int tint;
        final boolean hint;
        final RoundedRenderer.ReusablePanel dot = new RoundedRenderer.ReusablePanel();
        final ClientFonts.RetainedLabel title, subtitle;
        final float titleWidth, rowWidth;

        Content(String rawTitle, String rawSubtitle, IslandQueue.Type type, int tint, boolean hint, int limit) {
            this.rawTitle = rawTitle;
            this.rawSubtitle = rawSubtitle;
            this.type = type;
            this.tint = tint;
            this.hint = hint;
            String titleText = singleLine(rawTitle), subtitleText = singleLine(rawSubtitle);
            if (titleText.isEmpty()) {
                titleText = subtitleText;
                subtitleText = "";
            }
            int budget = limit - 2 * PADDING - DOT_SPACE;
            int subtitleSpace = subtitleText.isEmpty() || budget < 64 ? 0
                    : Math.min(budget / 3, ClientFonts.width(subtitleText) + TEXT_GAP);
            String headline = ClientFonts.fit(titleText, budget - subtitleSpace, true);
            title = ClientFonts.retain(headline, true);
            titleWidth = title.maxWidth();
            String detail = ClientFonts.fit(subtitleText, budget - (int) Math.ceil(titleWidth) - TEXT_GAP, false);
            subtitle = detail.isEmpty() ? null : ClientFonts.retain(detail, false);
            rowWidth = DOT_SPACE + titleWidth + (subtitle == null ? 0 : TEXT_GAP + subtitle.maxWidth());
        }

        boolean matches(IslandQueue.Message message, String detail, boolean showHint) {
            return type == message.type && tint == message.tint && hint == showHint
                    && rawTitle.equals(message.title) && rawSubtitle.equals(detail);
        }

        Content reflow(int limit) { return new Content(rawTitle, rawSubtitle, type, tint, hint, limit); }

        int dotColor(int accent) {
            return switch (type) {
                case SUCCESS -> 0xff77d7a1;
                case WARNING -> 0xffe9c576;
                case DANGER -> 0xffed8790;
                case INFO, PROGRESS -> tint == 0 ? accent : tint;
            };
        }

        private static String singleLine(String text) {
            if (text.length() > 160) {
                int end = Character.isHighSurrogate(text.charAt(159)) ? 159 : 160;
                text = text.substring(0, end) + "…";
            }
            return text.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').strip();
        }
    }
}
