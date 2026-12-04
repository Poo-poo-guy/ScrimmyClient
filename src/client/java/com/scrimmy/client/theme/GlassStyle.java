package com.scrimmy.client.theme;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.animation.AnimationClock;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

/** Dark glass palette and geometry. Color constants are ARGB. */
public final class GlassStyle {
    public static final int TINT = 0xff08090b;
    public static final int TEXT = 0xfff1f3f5, MUTED = 0xffb7bec7;
    public static final int SCRIM = 0x24000000;
    public static final int ROW = 0x0affffff, ROW_HOVER = 0x17ffffff, ROW_PRESSED = 0x06ffffff;
    public static final int SELECTION_OPACITY = 24, MIN_TEXT_LUMA = 156;
    public static final int TRACK = 0xff35383e, KNOB = 0xfff1f3f5;
    public static final int SMALL = 4, MEDIUM = 8, LARGE = 14;
    public static final float BORDER_WIDTH = 1, BORDER_TOP = .115f, BORDER_BOTTOM = .08f;
    public static final float TOP_HIGHLIGHT = .045f, HIGHLIGHT_DEPTH = .22f;
    public static final int SHADOW_SPREAD = 16, SHADOW_OFFSET = 4;
    public static final float SHADOW_OPACITY = .54f, SHADOW_FALLOFF = 5;
    public static final int BLUR_BASE_RADIUS = 6, BLUR_RADIUS_STEP = 2;
    public static final float MIN_TINT_OPACITY = .82f, TINT_COLOR_INFLUENCE = .055f;
    public static final float CONTROL_FREQUENCY = 28;

    private GlassStyle() {}

    public static int radius(int size) {
        return radius(size, ScrimmyClient.THEME.radius.get().intValue());
    }

    public static int radius(int size, int preference) {
        return preference == 0 ? 0 : Math.max(0, size + preference - MEDIUM);
    }

    public static int insetRadius(int containerRadius, int padding) {
        return Math.max(0, containerRadius - padding);
    }

    public static int insidePanel(int padding) { return insetRadius(radius(LARGE), padding); }

    public static int tint(int preference) {
        int result = 0xff000000;
        for (int shift = 0; shift < 24; shift += 8) {
            int dark = TINT >>> shift & 255, color = preference >>> shift & 255;
            result |= Math.round(dark + TINT_COLOR_INFLUENCE * color) << shift;
        }
        return result;
    }

    public static float tintOpacity(double preference) {
        float opacity = (float) Math.clamp(preference, 0, 1);
        return MIN_TINT_OPACITY + (1 - MIN_TINT_OPACITY) * opacity * opacity;
    }

    /** State is eased by the owning control so the same fill can be used by every row. */
    public static int row(float state) {
        float amount = Math.clamp(Math.abs(state), 0, 1);
        int base = ROW >>> 24, target = (state < 0 ? ROW_PRESSED : ROW_HOVER) >>> 24;
        return Math.round(base + (target - base) * amount) << 24 | 0xffffff;
    }

    public static float rowState(Animation motion, boolean hovered, boolean pressed) {
        int target = hovered ? (pressed ? -1 : 1) : 0;
        var theme = ScrimmyClient.THEME;
        if (!theme.animations.get()) motion.snap(target);
        return motion.spring(target, AnimationClock.UI.delta() * theme.animationSpeed.get(), CONTROL_FREQUENCY, 1);
    }

    public static int row(Animation motion, boolean hovered, boolean pressed) {
        return row(rowState(motion, hovered, pressed));
    }

    public static int selected(int fill) { return selected(fill, ScrimmyClient.THEME.accent.get()); }

    public static int selected(int fill, int accent) {
        return ((fill >>> 24) + SELECTION_OPACITY) << 24 | (accent & 0xffffff);
    }

    public static boolean pointerDown() {
        return GLFW.glfwGetMouseButton(Minecraft.getInstance().getWindow().handle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
    }

    /** Preserve a custom accent's hue while lifting dark text against the glass. */
    public static int readableText(int color) {
        int red = color >>> 16 & 255, green = color >>> 8 & 255, blue = color & 255;
        int luma = (54 * red + 183 * green + 19 * blue) >> 8;
        if (luma >= MIN_TEXT_LUMA) return color;
        float lift = (MIN_TEXT_LUMA - luma) / (float) (255 - luma);
        red += Math.round((255 - red) * lift);
        green += Math.round((255 - green) * lift);
        blue += Math.round((255 - blue) * lift);
        return color & 0xff000000 | red << 16 | green << 8 | blue;
    }

    public static int alpha(int color, float opacity) {
        return Math.round((color >>> 24) * Math.clamp(opacity, 0, 1)) << 24 | (color & 0xffffff);
    }
}
