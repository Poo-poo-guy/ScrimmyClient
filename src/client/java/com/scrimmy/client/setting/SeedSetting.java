package com.scrimmy.client.setting;

import net.minecraft.world.level.levelgen.WorldOptions;

import java.util.OptionalLong;

/** Keeps the entered text for editing and parses it with vanilla rules when needed. */
public final class SeedSetting extends Setting<String> {
    public SeedSetting() {
        super("seed", "Seed", "");
        tooltip("Click to edit the seed.");
    }

    public OptionalLong seed() {
        return WorldOptions.parseSeed(get());
    }
}
