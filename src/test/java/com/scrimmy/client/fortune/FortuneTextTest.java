package com.scrimmy.client.fortune;

import com.scrimmy.client.theme.RarityColors;
import org.junit.jupiter.api.Test;

import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class FortuneTextTest {
    @Test void weightedCutoffsUseTheSharedColorsAndSelectWithinEachList() {
        assertPick(79, 19, "Forecast: clear skies, cloudy motives.", 0);
        assertPick(80, 0, "Media base today.", RarityColors.RARE);
        assertPick(96, 7, "Today a media base finds you.", RarityColors.RARE);
        assertPick(97, 0, "The server gods smile on your elytra.", RarityColors.LEGENDARY);
        assertPick(99, 3, "You are the main character of this chunk.", RarityColors.LEGENDARY);
    }

    private static void assertPick(int weight, int index, String text, int glow) {
        Random random = new Random() {
            @Override public int nextInt(int bound) { return bound == 100 ? weight : index; }
        };
        assertEquals(new FortuneText.Pick(text, glow), FortuneText.pick(random));
    }
}
