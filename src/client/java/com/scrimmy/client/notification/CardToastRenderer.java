package com.scrimmy.client.notification;

import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.theme.GlassStyle;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;

/** Original two-line card layout. Entrance, glass, state easing and sizing live in the base. */
final class CardToastRenderer extends GlassToastRenderer {
    private final RoundedRenderer.ReusablePanel dot = new RoundedRenderer.ReusablePanel();
    CardToastRenderer() { super(ToastStyle.CARD, "Enabled", "Disabled"); }
    @Override protected float desiredWidth() {
        float detailWidth = Math.max(detail == null ? 0 : detail.width(), hint == null ? 0 : hint.width());
        return Math.max(176, Math.max(name.width(), detailWidth) + 44);
    }
    @Override protected void content(GuiGraphics g, ToastQueue.Toast toast, float width, float opacity,
                                     float state, int color, ScreenRectangle viewport) {
        g.pose().pushMatrix(); g.pose().translate(-width / 2 + 15, 17);
        float pulse = 1 + .2f * toast.pulse.value(); g.pose().scale(pulse, pulse);
        dot.fill(g, 6, 6, 3, alpha(color, opacity), viewport);
        g.pose().popMatrix();
        float x = -width / 2 + 29;
        name(g, x, 7, width - 42, opacity, viewport);
        if (detail == null) state(g, x, x, 22, opacity, state, color, false, viewport);
        else label(g, detail, x, 22, width - 42, alpha(color, opacity), viewport);
        var extras = toast.extras();
        if (hint != null && extras != null && extras.hintVisible()) {
            label(g, hint, x, 36, width - 42, alpha(GlassStyle.MUTED, opacity), viewport);
            extras.hintShown();
        }
    }
}
