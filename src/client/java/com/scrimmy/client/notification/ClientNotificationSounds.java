package com.scrimmy.client.notification;

import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

import java.util.EnumMap;
import java.util.Map;

/** Unregistered client-only handles. SoundManager resolves the JSON assets by identifier. */
public final class ClientNotificationSounds {
    private static final Map<ToggleSound, SoundEvent> ON = new EnumMap<>(ToggleSound.class);
    private static final Map<ToggleSound, SoundEvent> OFF = new EnumMap<>(ToggleSound.class);
    static {
        for (ToggleSound sound : ToggleSound.values()) {
            ON.put(sound, event(sound.onEvent));
            OFF.put(sound, event(sound.offEvent));
        }
    }
    private ClientNotificationSounds() {}
    public static SoundEvent get(ToggleSound sound, boolean enabled) { return (enabled ? ON : OFF).get(sound); }
    private static SoundEvent event(String name) {
        return SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("scrimmyclient", name));
    }
}
