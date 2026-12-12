package com.scrimmy.client.module.visual;

import com.google.gson.JsonObject;
import com.scrimmy.client.config.SettingCodec;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Random;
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

    @Test void hintModesApplyTheOneInFourChanceOnlyToEligibleFortunes() {
        var fortune = new Fortune(new LuckyRoll());
        var mode = fortune.settings().stream().filter(setting -> setting.key().equals("luckyRollHint"))
                .findFirst().orElseThrow();
        assertEquals("Sometimes", mode.get());
        assertTrue(fortune.pickHint(fixedRandom(0), 297, false) >= 0);
        for (int i = 1; i < 4; i++) assertEquals(-1, fortune.pickHint(fixedRandom(i), 297, false));

        JsonObject settings = new JsonObject();
        settings.addProperty("luckyRollHint", "Always");
        SettingCodec.read(settings, mode);
        assertTrue(fortune.pickHint(fixedRandom(1), 297, false) >= 0);
        assertEquals(-1, fortune.pickHint(fixedRandom(0), -1, false));
        assertEquals(-1, fortune.pickHint(fixedRandom(0), 297, true));

        settings.addProperty("luckyRollHint", "Never");
        SettingCodec.read(settings, mode);
        assertEquals(-1, fortune.pickHint(fixedRandom(0), 297, false));
    }

    @Test void lastDisplayedHintIsExcludedAfterRestoringSettings() {
        Fortune source = new Fortune(new LuckyRoll());
        JsonObject saved = new JsonObject();
        saved.addProperty("lastHint", 0);
        source.extraConfig(saved);
        Fortune restored = new Fortune(new LuckyRoll());
        restored.extraConfig(source.extraConfig());
        assertEquals(1, restored.pickHint(fixedRandom(0), 297, false));
    }

    private static Random fixedRandom(int result) {
        return new Random() {
            @Override public int nextInt(int bound) { return result; }
        };
    }
}
