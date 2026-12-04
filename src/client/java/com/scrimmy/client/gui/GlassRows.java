package com.scrimmy.client.gui;

import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.theme.GlassStyle;

import java.util.Arrays;

/** Retains the interaction state for screens that draw rows and buttons directly. */
final class GlassRows {
    private final Animation[] buttons;
    private Animation[] rows = new Animation[0];
    private int mouseX, mouseY, nextButton;
    private boolean pressed;

    GlassRows(int buttons) { this.buttons = grow(new Animation[0], buttons); }

    void resize(int count) {
        if (count > rows.length) rows = grow(rows, count);
    }

    private static Animation[] grow(Animation[] old, int size) {
        Animation[] result = Arrays.copyOf(old, size);
        for (int i = old.length; i < size; i++) result[i] = new Animation();
        return result;
    }

    void frame(int x, int y) {
        mouseX = x;
        mouseY = y;
        nextButton = 0;
        pressed = GlassStyle.pointerDown();
    }

    boolean over(int x, int y, int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    boolean pressed() { return pressed; }
    Animation row(int index) { return rows[index]; }
    Animation button(int index) { return buttons[index]; }
    Animation nextButton() { return buttons[nextButton++]; }
}
