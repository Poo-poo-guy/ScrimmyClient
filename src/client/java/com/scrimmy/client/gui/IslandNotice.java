package com.scrimmy.client.gui;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.render.PanelBlur;
import com.scrimmy.client.render.RoundedRenderer;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.resources.Identifier;

/** A single transient, top-center glass notice. */
public final class IslandNotice {
    private static final int HEIGHT = 34, PADDING = 10;
    private static final float DURATION = 5;
    private final String title;
    private final RoundedRenderer.ReusablePanel panel = new RoundedRenderer.ReusablePanel();
    private final PanelBlur blur = new PanelBlur();
    private ScreenRectangle viewport;
    private String text, visibleText;
    private int textWidth, titleWidth;
    private long started;

    public IslandNotice(String title) {
        this.title = title;
    }

    public void initialize(String id) {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("scrimmyclient", id), (graphics, delta) -> draw(graphics));
    }

    public void show(Minecraft client, String message) {
        text = message;
        titleWidth = client.font.width(title);
        viewport = null;
        started = System.nanoTime();
    }

    public void clear() {
        text = null;
        visibleText = null;
        blur.close();
    }

    private void draw(GuiGraphics graphics) {
        if (text == null) return;
        float age = (System.nanoTime() - started) / 1_000_000_000f;
        if (age >= DURATION) {
            clear();
            return;
        }
        var client = Minecraft.getInstance();
        if (client.level == null || client.options.hideGui) return;
        var theme = ScrimmyClient.THEME;
        int width = graphics.guiWidth(), height = graphics.guiHeight();
        if (viewport == null || viewport.width() != width || viewport.height() != height) {
            viewport = new ScreenRectangle(0, 0, width, height);
            visibleText = client.font.plainSubstrByWidth(text, Math.max(0, width - 4 * PADDING));
            textWidth = client.font.width(visibleText);
        }

        int panelWidth = Math.max(titleWidth, textWidth) + 2 * PADDING;
        float opacity = 1;
        if (theme.animations.get()) {
            float speed = theme.animationSpeed.get().floatValue();
            opacity = GuiStyle.eased(Math.min(1, age * speed / .25f))
                    * GuiStyle.eased(Math.min(1, (DURATION - age) * speed / .4f));
        }

        if (theme.blur.get() >= 1 && client.screen == null) blur.capture(client, theme.blur.get().intValue());
        else blur.close();
        graphics.pose().pushMatrix();
        graphics.pose().translate(width / 2f, 8 - (1 - opacity) * HEIGHT);
        int accent = theme.accent.get();
        panel.draw(graphics, panelWidth, HEIGHT, theme.radius.get().intValue(),
                alpha(theme.glassTint.get(), opacity * theme.opacity.get().floatValue()),
                alpha(accent, opacity * .5f),
                alpha(theme.glassTint.get(), opacity * theme.shadow.get().floatValue()), viewport, blur.texture());
        GuiStyle.drawText(graphics, client.font, title, -titleWidth / 2, 6, alpha(accent, opacity));
        GuiStyle.drawText(graphics, client.font, visibleText, -textWidth / 2, 20, alpha(GuiStyle.TEXT, opacity));
        graphics.pose().popMatrix();
    }

    private static int alpha(int color, float opacity) {
        return ((int) (255 * opacity) << 24) | (color & 0xffffff);
    }
}
