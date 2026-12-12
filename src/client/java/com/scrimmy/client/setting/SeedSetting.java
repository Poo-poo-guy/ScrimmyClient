package com.scrimmy.client.setting;

import net.minecraft.world.level.levelgen.WorldOptions;

import java.util.OptionalLong;

/** Stores the vanilla-parsed value so the original input need only live in the editor. */
public final class SeedSetting extends Setting<String> {
    public SeedSetting() {
        super("seed", "Seed", "");
        tooltip("Click to type or paste a seed. Enter saves, empty Enter clears, Esc cancels.");
    }

    public OptionalLong seed() {
        return WorldOptions.parseSeed(get());
    }

    @Override protected String sanitize(String value) {
        OptionalLong seed = WorldOptions.parseSeed(value);
        return seed.isPresent() ? Long.toString(seed.getAsLong()) : "";
    }
}
