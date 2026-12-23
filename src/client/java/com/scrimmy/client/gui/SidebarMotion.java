package com.scrimmy.client.gui;

import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.animation.Easing;

/** Motion tunables for the Sidebar. Durations and delays are in seconds. */
final class SidebarMotion {
    static final double WINDOW_OPEN = .26, WINDOW_CLOSE = .19;
    static final float WINDOW_START_SCALE = .96f;
    static final int WINDOW_SCALE_STEPS = 160;
    static final double CARD_IN = .17, CARD_OUT = .13, CARD_STAGGER = .009, MAX_STAGGER = .045;
    static final float CARD_ENTER_SLIDE = 9, CARD_EXIT_SLIDE = 7;
    static final double SETTINGS_IN = .20, SETTINGS_OUT = .15, HEADER_DURATION = .15;
    static final float SETTINGS_SLIDE = 12, HEADER_SLIDE = 4;
    static final double SCROLLBAR_HOLD = .24;
    static final double FAST_MULTIPLIER = 1.65;
    static final float EPSILON = .001f;

    enum Spring {
        INDICATOR(25, .92), REFLOW(31, .96), HOVER(32, 1),
        TOGGLE(25, .91), SCROLL(19, 1), SCROLLBAR(20, 1), SETTING(26, 1);

        final double frequency, damping;
        Spring(double frequency, double damping) {
            this.frequency = frequency;
            this.damping = damping;
        }
    }

    private SidebarMotion() {}

    static boolean settled(Animation value, double target) {
        return Math.abs(value.value() - target) < EPSILON && Math.abs(value.velocity()) < .008;
    }

    static float spring(Animation value, double target, double dt, boolean instant, Spring tuning) {
        if (instant || settled(value, target)) {
            if (value.value() != (float) target || value.velocity() != 0) value.snap(target);
            return (float) target;
        }
        return value.spring(target, dt, tuning.frequency, tuning.damping);
    }

    static float ease(Animation value, float target, double dt, boolean instant, double duration, double delay) {
        if (value.value() == target && value.velocity() == 0) return target;
        if (instant) {
            value.snap(target);
            return target;
        }
        return unit(value.tween(target, dt, duration, Easing.OUT_CUBIC, delay));
    }

    static float unit(float value) { return Math.max(0, Math.min(1, value)); }
}
