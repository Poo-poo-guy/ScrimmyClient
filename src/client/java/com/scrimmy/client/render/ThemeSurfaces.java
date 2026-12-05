package com.scrimmy.client.render;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.animation.AnimationClock;
import com.scrimmy.client.theme.GlassStyle;
import com.scrimmy.client.theme.SurfaceStyle;
import com.scrimmy.client.theme.UiTokens;

/** The animation between the saved Solid and Glass appearances. */
public final class ThemeSurfaces {
    private static final Animation GLASS = new Animation(1);
    private ThemeSurfaces() {}

    public static void frame() {
        var theme = ScrimmyClient.THEME;
        SurfaceStyle style = SurfaceStyle.get(theme.style.get());
        double dt = AnimationClock.UI.delta() * theme.animationSpeed.get();
        GLASS.spring(style.glass(), dt, UiTokens.STATE_FREQUENCY, 1);
        theme.colors.frame(dt, theme.animations.get());
    }

    public static float glass() { return Math.clamp(GLASS.value(), 0, 1); }

    static int tint() { return GlassStyle.tint(ScrimmyClient.THEME.glassTint.get()); }

    static int blurWeight(double opacity) {
        return blurWeight(opacity, 1);
    }

    static int blurWeight(double opacity, float mix) {
        return Math.round(255 * (1 - GlassStyle.tintOpacity(opacity)) * glass() * mix);
    }
}
