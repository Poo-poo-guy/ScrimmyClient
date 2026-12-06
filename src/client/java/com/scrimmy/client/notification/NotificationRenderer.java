package com.scrimmy.client.notification;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.gui.HudEditorScreen;
import com.scrimmy.client.hud.HudLayout;
import com.scrimmy.client.animation.AnimationClock;
import com.scrimmy.client.animation.AnimationStyle;
import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.PanelBlur;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;

/** Both existing hooks use this coordinator; style renderers share retained glass and layout behavior. */
public final class NotificationRenderer {
    private static final GlassToastRenderer[] CARDS = new GlassToastRenderer[ToastQueue.LIMIT];
    private static final GlassToastRenderer[] PILLS = new GlassToastRenderer[ToastQueue.LIMIT];
    private static final PanelBlur BLUR = new PanelBlur();
    private static final HudLayout.Element PLACEMENT = HudLayout.register("notifications", "Notifications", NotificationRenderer::defaultBounds);
    private static final float[] WIDTHS = new float[ToastQueue.LIMIT];
    private static long frame, drawnFrame = -1, measuredFrame = -1;
    private static float stackWidth, stackHeight;
    private static ScreenRectangle viewport;
    static {
        for (int i = 0; i < ToastQueue.LIMIT; i++) { CARDS[i] = new CardToastRenderer(); PILLS[i] = new PillToastRenderer(); }
    }
    private NotificationRenderer() {}
    public static void beginFrame() { frame++; }
    private static GlassToastRenderer renderer(ToastQueue.Toast toast) { return (toast.style() == ToastStyle.PILL ? PILLS : CARDS)[toast.slot]; }
    /** Prepare glyphs only on ticks/content changes, preserving the allocation-free notification draw path. */
    public static void prepare() {
        ToastQueue queue = NotificationCenter.TOASTS;
        int revision = ClientFonts.revision();
        for (int i = 0; i < queue.size(); i++) {
            ToastQueue.Toast toast = queue.get(i);
            renderer(toast).prepare(toast, revision);
        }
        Minecraft mc = Minecraft.getInstance();
        int width = mc.getWindow().getGuiScaledWidth(), height = mc.getWindow().getGuiScaledHeight();
        if (viewport == null || viewport.width() != width || viewport.height() != height) viewport = new ScreenRectangle(0, 0, width, height);
    }
    private static void defaultBounds(HudLayout.Bounds bounds, int sw, int sh) {
        NotificationSettings settings = NotificationCenter.settings();
        ToastStyle style = settings.selectedStyle();
        float w = measuredFrame == frame && stackWidth > 0 ? stackWidth
                : Math.max(32, Math.min(style == ToastStyle.CARD ? 190 : 132, sw - 24));
        float h = measuredFrame == frame && stackHeight > 0 ? stackHeight : style.height();
        String corner = settings.position.get();
        bounds.set(corner.endsWith("Right") ? sw - 12 - w : 12, corner.startsWith("Bottom") ? sh - 12 - h : 12, w, h);
    }

    public static void render(GuiGraphics g) {
        ToastQueue queue = NotificationCenter.TOASTS;
        NotificationSettings settings = NotificationCenter.settings();
        if (!settings.enabled.get()) queue.clearToggles();
        Minecraft mc = Minecraft.getInstance();
        if (drawnFrame == frame || mc.getOverlay() != null || (queue.size() == 0 && queue.waiting() == 0)) return;
        drawnFrame = frame;
        var theme = ScrimmyClient.THEME;
        boolean animated = theme.animations.get();
        AnimationStyle style = AnimationStyle.get(theme.animation.get());
        double dt = AnimationClock.UI.delta() * theme.animationSpeed.get();
        queue.update(System.nanoTime() * 1e-9, AnimationClock.UI.delta(), animated, theme.animationSpeed.get(), style);
        int sw = g.guiWidth(), sh = g.guiHeight();
        if (queue.size() == 0 || viewport == null || viewport.width() != sw || viewport.height() != sh) return;

        HudLayout.Bounds bounds = null;
        if (PLACEMENT.customized() || mc.screen instanceof HudEditorScreen) {
            measuredFrame = frame;
            stackWidth = stackHeight = 0;
            for (int i = 0; i < queue.size(); i++) {
                ToastQueue.Toast toast = queue.get(i);
                float width = WIDTHS[i] = renderer(toast).measure(toast, sw, dt, animated);
                if (width <= 0) continue;
                stackWidth = Math.max(stackWidth, Math.round(width));
                stackHeight = Math.max(stackHeight, Math.max(0, toast.offset.value()) + toast.style().height());
            }
            if (PLACEMENT.customized() && stackWidth > 0) bounds = PLACEMENT.place(sw, sh, stackWidth, stackHeight);
        }

        BLUR.capture(mc);
        g.nextStratum();
        String corner = settings.position.get();
        boolean right = bounds == null ? corner.endsWith("Right") : bounds.x + bounds.width / 2 >= sw / 2f;
        boolean bottom = bounds == null ? corner.startsWith("Bottom") : bounds.y + bounds.height / 2 >= sh / 2f;
        for (int i = 0; i < queue.size(); i++) {
            ToastQueue.Toast toast = queue.get(i);
            GlassToastRenderer renderer = renderer(toast);
            float w = measuredFrame == frame ? WIDTHS[i] : renderer.measure(toast, sw, dt, animated);
            if (w <= 0) continue;
            float slide = (right ? 1 : -1) * (w + 20) * (1 - toast.reveal.value());
            float x, y, scale = 1;
            if (bounds == null) {
                x = (right ? sw - 12 - w / 2 : 12 + w / 2) + slide;
                y = bottom ? sh - 12 - toast.style().height() - toast.offset.value() : 12 + toast.offset.value();
            } else {
                scale = bounds.scale;
                float width = Math.round(w) * scale, height = toast.style().height() * scale;
                float left = right ? bounds.x + bounds.width - width : bounds.x;
                x = HudLayout.clampOrigin(left + slide * scale, width, sw) + width / 2;
                float offset = Math.max(0, toast.offset.value()) * scale;
                y = bottom ? bounds.y + bounds.height - height - offset : bounds.y + offset;
            }
            renderer.render(g, toast, settings, style, dt, animated, w, x, y, scale, viewport, BLUR.texture());
        }
    }
}
