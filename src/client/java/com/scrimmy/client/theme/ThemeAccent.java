package com.scrimmy.client.theme;

import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.animation.Easing;
import com.scrimmy.client.setting.ColorSetting;
import com.scrimmy.client.setting.GradientSetting;
import com.scrimmy.client.setting.ModeSetting;

/** Saved picker color and the shared, contrast-safe color sampled by renderers. */
public final class ThemeAccent {
    public enum Preset {
        CYAN("Cyan", 0xff70d6db), VIOLET("Violet", 0xffb693ee),
        ROSE("Rose", 0xfff494a5), AMBER("Amber", 0xffffcf78);

        public final String label;
        public final int color;

        Preset(String label, int color) {
            this.label = label;
            this.color = color;
        }
    }

    private static final String CUSTOM = "Custom";
    private static final Preset[] PRESETS = Preset.values();
    private static final double FADE_SECONDS = .18;

    public final ColorSetting picked = new ColorSetting("accent", "Accent", Preset.CYAN.color);
    private final ModeSetting choice = new ModeSetting("accentPreset", "Accent preset", Preset.CYAN.label,
            Preset.CYAN.label, Preset.VIOLET.label, Preset.ROSE.label, Preset.AMBER.label, CUSTOM);
    private final Animation fade = new Animation(1);
    private int displayed = Preset.CYAN.color, target = displayed, from = displayed;
    private int sampled = Preset.CYAN.color;

    public int displayed() { return displayed; }

    public ModeSetting choice() { return choice; }

    public Preset selected() {
        for (Preset preset : PRESETS) {
            if (choice.get().equals(preset.label) && picked.get() == preset.color) return preset;
        }
        return null;
    }

    public void select(Preset preset, boolean instant) {
        picked.set(preset.color);
        choice.set(preset.label);
        if (instant) snap();
    }

    public void custom(int color, boolean instant) {
        picked.set(color | 0xff000000);
        choice.set(CUSTOM);
        if (instant) snap();
    }

    /** Legacy profiles have only the integer accent. Keep it authoritative when the fields disagree. */
    public void restore(boolean hasSavedChoice) {
        if (!hasSavedChoice || (!choice.get().equals(CUSTOM) && selected() == null)) {
            String name = CUSTOM;
            for (Preset preset : PRESETS) if (preset.color == picked.get()) { name = preset.label; break; }
            choice.set(name);
        }
        snap();
    }

    void reset() {
        picked.reset();
        choice.reset();
        snap();
    }

    private void snap() {
        sampled = picked.get();
        displayed = target = from = readable(sampled | 0xff000000);
        fade.snap(1);
    }

    public void frame(double seconds, boolean animated) {
        int raw = picked.get();
        if (!animated) {
            if (sampled != raw || fade.value() < 1) snap();
            return;
        }
        if (raw != sampled) {
            sampled = raw;
            int next = readable(raw | 0xff000000);
            if (next != target) {
                from = displayed;
                target = next;
                fade.snap(0);
            }
        }
        if (fade.value() < 1)
            displayed = readable(GradientSetting.mix(from, target, fade.tween(1, seconds, FADE_SECONDS, Easing.OUT_CUBIC, 0)) | 0xff000000);
    }

    /** Mix toward white just enough to meet the dark-glass luminance floor, keeping hue and alpha. */
    public static int readable(int color) {
        int red = color >>> 16 & 255, green = color >>> 8 & 255, blue = color & 255;
        int luma = (54 * red + 183 * green + 19 * blue) >> 8;
        if (luma >= GlassStyle.MIN_TEXT_LUMA) return color;
        float lift = (GlassStyle.MIN_TEXT_LUMA - luma) / (float) (255 - luma);
        red += (int) Math.ceil((255 - red) * lift);
        green += (int) Math.ceil((255 - green) * lift);
        blue += (int) Math.ceil((255 - blue) * lift);
        return (color & 0xff000000) | red << 16 | green << 8 | blue;
    }

    /** RGB with an optional leading '#'. A negative result indicates incomplete or invalid input. */
    public static int parseRgb(String text) {
        int start = text.startsWith("#") ? 1 : 0;
        if (text.length() - start != 6) return -1;
        int rgb = 0;
        for (int i = start; i < text.length(); i++) {
            int digit = Character.digit(text.charAt(i), 16);
            if (digit < 0) return -1;
            rgb = rgb << 4 | digit;
        }
        return rgb;
    }
}
