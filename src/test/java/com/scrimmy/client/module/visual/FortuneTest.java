package com.scrimmy.client.module.visual;

import com.google.gson.JsonObject;
import com.scrimmy.client.config.SettingCodec;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import static org.junit.jupiter.api.Assertions.*;

class FortuneTest {
    @Test void lastShownDateSurvivesASettingsRoundTripAndEveryJoinBypassesIt() {
        Fortune source = new Fortune(new LuckyRoll());
        LocalDate day = LocalDate.of(2026, 12, 6);
        assertTrue(source.due(day));
        JsonObject saved = new JsonObject();
        saved.addProperty("lastShown", day.toString());
        source.extraConfig(saved);
        Fortune restored = new Fortune(new LuckyRoll());
        restored.extraConfig(source.extraConfig());
        assertFalse(restored.due(day));
        assertTrue(restored.due(day.plusDays(1)));

        JsonObject settings = new JsonObject();
        settings.addProperty("oncePerDay", false);
        restored.settings().forEach(setting -> SettingCodec.read(settings, setting));
        assertTrue(restored.due(day));
    }

    @Test void invalidSavedDateAllowsAFortune() {
        Fortune fortune = new Fortune(new LuckyRoll());
        JsonObject saved = new JsonObject();
        saved.addProperty("lastShown", "2026-02-31");
        fortune.extraConfig(saved);
        assertTrue(fortune.due(LocalDate.of(2026, 2, 28)));
        assertFalse(fortune.extraConfig().has("lastShown"));
    }
}
