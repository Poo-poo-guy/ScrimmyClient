package com.scrimmy.client.gui;

import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.theme.GlassStyle;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;

/** Keeps the vanilla button's input, focus and narration while drawing a glass row. */
public final class GlassButton extends Button {
    private final Animation motion = new Animation();

    GlassButton(int x, int y, int width, int height, String label, OnPress action) {
        super(x, y, width, height, ClientFonts.component(label), action, DEFAULT_NARRATION);
    }

    @Override protected void renderContents(GuiGraphics g, int mouseX, int mouseY, float delta) {
        int x = getX(), y = getY(), width = getWidth(), height = getHeight();
        int fill = GlassStyle.row(motion, isActive() && isHoveredOrFocused(), isHovered() && GlassStyle.pointerDown());
        if (isFocused()) fill = GlassStyle.selected(fill);
        RoundedRenderer.rounded(g, x, y, width, height, GlassStyle.insidePanel(12), GlassStyle.alpha(fill, alpha));
        renderDefaultLabel(g.textRendererForWidget(this, GuiGraphics.HoveredTextEffects.NONE));
    }
}
