package com.scrimmy.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

final class GuiStyle {
    static final int TEXT = 0xffe5f1f8;

    private GuiStyle() {}

    static float eased(float value) {
        return value * value * (3 - 2 * value);
    }

    static void drawText(GuiGraphics graphics, Font font, String text, int x, int y, int color) {
        graphics.drawString(font, text, x, y, color, false);
    }
}
