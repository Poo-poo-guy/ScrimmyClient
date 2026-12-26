package com.scrimmy.client.notification;

import java.util.Arrays;

/**
 * The selectable module toggle sounds. To add one: put its .ogg files in assets/scrimmyclient/sounds,
 * add its two events to sounds.json, then add one line here.
 */
public enum ToggleSound {
    SOFT_KEYS("Soft Keys", "soft_keys_on", "soft_keys_off", 1.0f),
    AULA_CLICK("Aula Click", "notification_on", "notification_off", .82f);

    public final String label, onEvent, offEvent;
    /** Lets a single recording serve both states; sounds with their own OFF recording use 1. */
    public final float offPitch;

    ToggleSound(String label, String onEvent, String offEvent, float offPitch) {
        this.label = label;
        this.onEvent = onEvent;
        this.offEvent = offEvent;
        this.offPitch = offPitch;
    }

    public static String[] labels() { return Arrays.stream(values()).map(sound -> sound.label).toArray(String[]::new); }

    public static ToggleSound byLabel(String label) {
        for (ToggleSound sound : values()) if (sound.label.equals(label)) return sound;
        return SOFT_KEYS;
    }
}
