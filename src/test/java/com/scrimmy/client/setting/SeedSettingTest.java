package com.scrimmy.client.setting;

import com.google.gson.JsonObject;
import com.scrimmy.client.config.SettingCodec;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SeedSettingTest {
    @Test void preservesEditableTextThroughLocalConfig() {
        var seed = new SeedSetting();
        seed.set("  Example world  ");
        var config = new JsonObject();
        SettingCodec.write(config, seed);
        var restored = new SeedSetting();
        SettingCodec.read(config, restored);

        assertEquals("  Example world  ", restored.get());
        assertEquals("Example world".hashCode(), restored.seed().orElseThrow());
    }

    @Test void acceptsExistingNumericSeedAndClearsWithEmptyInput() {
        var config = new JsonObject();
        config.addProperty("seed", "-9876543210");
        var seed = new SeedSetting();
        SettingCodec.read(config, seed);

        assertEquals("-9876543210", seed.get());
        assertEquals(-9876543210L, seed.seed().orElseThrow());
        seed.set("");
        assertTrue(seed.seed().isEmpty());
    }
}
