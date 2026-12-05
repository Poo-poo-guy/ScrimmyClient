package com.scrimmy.client.theme;

import com.google.gson.JsonObject;
import com.scrimmy.client.config.SettingCodec;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ThemeAccentTest {
    private static ThemeAccent load(JsonObject json) {
        ThemeAccent model = new ThemeAccent();
        SettingCodec.read(json, model.picked);
        SettingCodec.read(json, model.choice());
        model.restore(json.has(model.choice().key()));
        return model;
    }

    @Test void legacyAccentRemainsAuthoritativeAndIsClassifiedOnLoad() {
        JsonObject json = new JsonObject();
        json.addProperty("accent", ThemeAccent.Preset.ROSE.color);
        assertEquals(ThemeAccent.Preset.ROSE, load(json).selected());

        json.addProperty("accent", 0x40120304);
        json.addProperty("accentPreset", "Rose");
        ThemeAccent restored = load(json);
        assertEquals(Integer.valueOf(0x40120304), restored.picked.get());
        assertNull(restored.selected());
        assertEquals("Custom", restored.choice().get());
        assertEquals(255, restored.displayed() >>> 24);
    }

    @Test void customChoiceRoundTripsEvenWhenItMatchesAPreset() {
        ThemeAccent model = new ThemeAccent();
        model.custom(ThemeAccent.Preset.VIOLET.color, true);
        JsonObject json = new JsonObject();
        SettingCodec.write(json, model.picked);
        SettingCodec.write(json, model.choice());

        ThemeAccent restored = load(json);
        assertEquals(Integer.valueOf(ThemeAccent.Preset.VIOLET.color), restored.picked.get());
        assertEquals("Custom", restored.choice().get());
        assertNull(restored.selected());
    }

    @Test void dragIsImmediateAndReadabilityDoesNotChangeTheSavedColor() {
        ThemeAccent model = new ThemeAccent();
        model.custom(0x000006, true);
        assertEquals(Integer.valueOf(0xff000006), model.picked.get());
        int rgb = model.displayed();
        int luma = (54 * (rgb >>> 16 & 255) + 183 * (rgb >>> 8 & 255) + 19 * (rgb & 255)) >> 8;
        assertTrue(luma >= GlassStyle.MIN_TEXT_LUMA);

        model.select(ThemeAccent.Preset.AMBER, false);
        assertEquals(rgb, model.displayed());
        model.frame(.04, true);
        assertNotEquals(rgb, model.displayed());
        assertNotEquals(ThemeAccent.Preset.AMBER.color, model.displayed());
        model.frame(.2, true);
        assertEquals(ThemeAccent.Preset.AMBER.color, model.displayed());
    }

    @Test void hexParsingRequiresCompleteRgb() {
        assertEquals(0x00a4ff, ThemeAccent.parseRgb("#00a4ff"));
        assertEquals(0x32d201, ThemeAccent.parseRgb("32D201"));
        assertEquals(-1, ThemeAccent.parseRgb("#f0f"));
        assertEquals(-1, ThemeAccent.parseRgb("FF00PG"));
    }
}
