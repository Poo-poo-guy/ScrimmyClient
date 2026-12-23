package com.scrimmy.client.notification;

import com.scrimmy.client.theme.GlassStyle;
import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.animation.AnimationStyle;
import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.setting.GradientSetting;
import com.scrimmy.client.theme.UiTokens;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;

/** Retained common glass, placement, sizing and state transitions; subclasses supply only content layout. */
abstract class GlassToastRenderer {
    private final ToastStyle style;
    private final String onText, offText;
    private final RoundedRenderer.ReusablePanel panel = new RoundedRenderer.ReusablePanel();
    private RoundedRenderer.ReusablePanel glow;
    private final Animation width, backgroundOpacity = new Animation(.78), radius, tint = new Animation(1);
    protected ClientFonts.RetainedLabel name, on, off, detail, hint;
    private int revision = -1;
    private long generation = -1;
    private String preparedName, preparedDetail, preparedHint;

    GlassToastRenderer(ToastStyle style, String onText, String offText) {
        this.style = style; this.onText = onText; this.offText = offText;
        width = new Animation(style == ToastStyle.CARD ? 190 : 132);
        radius = new Animation(style == ToastStyle.CARD ? 8 : style.height() / 2);
    }
    final void prepare(ToastQueue.Toast toast, int fontRevision) {
        if (revision != fontRevision) {
            on = ClientFonts.retain(onText, false); off = ClientFonts.retain(offText, false);
        }
        if (revision != fontRevision || !toast.name().equals(preparedName)) {
            name = ClientFonts.retain(toast.name(), true); preparedName = toast.name();
        }
        if (revision != fontRevision || !java.util.Objects.equals(toast.detail(), preparedDetail)) {
            preparedDetail = toast.detail();
            detail = preparedDetail == null ? null : ClientFonts.retain(preparedDetail, false);
        }
        var extras = toast.extras();
        String hintText = extras == null ? null : extras.hint();
        if (revision != fontRevision || !java.util.Objects.equals(hintText, preparedHint)) {
            preparedHint = hintText;
            hint = hintText == null ? null : ClientFonts.retain(hintText, false);
        }
        if (extras != null && toast.tint() != 0 && glow == null) glow = new RoundedRenderer.ReusablePanel();
        // Queued cards wait for prepared glyphs before starting their visible entrance.
        if (generation != toast.generation()) toast.reveal.snap(0);
        revision = fontRevision; generation = toast.generation();
    }
    final float measure(ToastQueue.Toast toast, int screenWidth, double dt, boolean animated) {
        if (name == null || revision != ClientFonts.revision() || generation != toast.generation()
                || toast.reveal.value() < .001f) return 0;
        float available = Math.max(32, Math.min(260, screenWidth - 24));
        return move(width, Math.min(desiredWidth(), available), dt, animated);
    }

    final void render(GuiGraphics g, ToastQueue.Toast toast, NotificationSettings settings, AnimationStyle motion,
                      double dt, boolean animated, float w, float x, float y, float scale,
                      ScreenRectangle viewport, TextureSetup texture) {
        float opacity = Math.clamp(toast.reveal.value(), 0, 1);
        float background = move(backgroundOpacity, settings.opacity.get(), dt, animated);
        float corner = move(radius, settings.radius(style, GlassStyle.radius(GlassStyle.MEDIUM)), dt, animated);
        float accentMix = move(tint, settings.accentTint.get() ? 1 : 0, dt, animated);
        float state = Math.clamp(toast.state.value(), 0, 1);
        int accent = GlassStyle.accent();
        int stateColor = GradientSetting.mix(GlassStyle.MUTED,
                GradientSetting.mix(GlassStyle.TEXT, GlassStyle.readableText(accent), accentMix), state);
        if (toast.tint() != 0) stateColor = toast.tint();
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        float zoom = scale * (1 - motion.zoom() * (1 - opacity));
        g.pose().scale(zoom, zoom);
        panel.surface(g, Math.round(w), toast.height(), Math.round(corner), opacity, background, viewport, texture);
        var extras = toast.extras();
        if (extras != null && toast.tint() != 0 && glow != null) {
            glow.outline(g, Math.round(w), toast.height(), Math.round(corner), alpha(stateColor, .36f * opacity), viewport);
        }
        content(g, toast, w, opacity, state, stateColor, viewport);
        g.pose().popMatrix();
        if (extras != null && opacity >= .8f) extras.shown();
    }
    protected abstract float desiredWidth();
    protected abstract void content(GuiGraphics g, ToastQueue.Toast toast, float width, float opacity,
                                    float state, int stateColor, ScreenRectangle viewport);
    protected final void name(GuiGraphics g, float x, float y, float room, float opacity, ScreenRectangle viewport) {
        label(g, name, x, y, room, alpha(GlassStyle.TEXT, opacity), viewport);
    }
    protected final void label(GuiGraphics g, ClientFonts.RetainedLabel text, float x, float y,
                               float room, int color, ScreenRectangle viewport) {
        float scale = Math.min(1, Math.max(1, room) / Math.max(1, text.width()));
        g.pose().pushMatrix(); g.pose().translate(x, y); g.pose().scale(scale, scale);
        text.draw(g, 0, 0, color, viewport);
        g.pose().popMatrix();
    }
    protected final void state(GuiGraphics g, float onX, float offX, float y, float opacity, float state,
                               int color, boolean tintOff, ScreenRectangle viewport) {
        on.draw(g, onX, y + 3 * (1 - state), alpha(color, opacity * state), viewport);
        off.draw(g, offX, y - 3 * state, alpha(tintOff ? color : GlassStyle.MUTED, opacity * (1 - state)), viewport);
    }
    private static float move(Animation animation, double target, double dt, boolean enabled) {
        if (!enabled) { animation.snap(target); return animation.value(); }
        return animation.spring(target, dt, UiTokens.STATE_FREQUENCY, 1);
    }
    protected static int alpha(int color, float opacity) { return (Math.clamp(Math.round((color >>> 24) * opacity), 0, 255) << 24) | (color & 0xffffff); }
}
