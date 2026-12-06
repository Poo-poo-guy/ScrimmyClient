package com.scrimmy.client.luckyroll;

import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class LuckyRollTargetTest {
    private static final int HALF = LuckyRollTarget.BORDER_HALF_SIZE;

    @Test void nearACornerEveryRollStaysWithinBoundsAndKeepsItsDistance() {
        Random random = new Random(217);
        double x = HALF - 1.25, z = -HALF + .75;
        for (int i = 0; i < 10_000; i++) {
            LuckyRollTarget target = LuckyRollTarget.pick(random, x, z, 225_000, 2_000,
                    -1_000_000, -1_000_000, 1_000_000, 1_000_000, false);
            assertNotNull(target);
            assertTrue(Math.abs(target.x()) <= HALF && Math.abs(target.z()) <= HALF);
            assertTrue(target.distance() >= 2_000 && target.distance() <= 225_000);
            assertEquals(target.distance(), target.distanceFrom(x, z), .000001);
            assertEquals(LuckyRollTarget.Rarity.PLAIN, target.rarity());
        }
    }

    @Test void distancesFallInTheirRarityBandsWithWeightedOdds() {
        Random random = new Random(423);
        EnumMap<LuckyRollTarget.Rarity, Integer> counts = new EnumMap<>(LuckyRollTarget.Rarity.class);
        for (int i = 0; i < 10_000; i++) {
            LuckyRollTarget target = LuckyRollTarget.pick(random, 0, 0, 2_000, 22_000, -HALF, -HALF, HALF, HALF, true);
            assertNotNull(target);
            counts.merge(target.rarity(), 1, Integer::sum);
            double lower = switch (target.rarity()) {
                case COMMON -> 2_000;
                case RARE -> 12_000;
                case LEGENDARY -> 19_000;
                case PLAIN -> throw new AssertionError("Expected a rarity");
            };
            double upper = switch (target.rarity()) {
                case COMMON -> 12_000;
                case RARE -> 19_000;
                case LEGENDARY -> 22_000;
                case PLAIN -> throw new AssertionError("Expected a rarity");
            };
            assertTrue(target.distance() >= lower && target.distance() <= upper);
        }
        assertEquals(7_500, counts.get(LuckyRollTarget.Rarity.COMMON), 150);
        assertEquals(2_000, counts.get(LuckyRollTarget.Rarity.RARE), 150);
        assertEquals(500, counts.get(LuckyRollTarget.Rarity.LEGENDARY), 100);
    }

    @Test void tighterBorderCanRejectAnUnreachableRangeOrGiveAnExactTangent() {
        Random random = new Random(319);
        assertNull(LuckyRollTarget.pick(random, 100, 100, 100, 1_000, 75, 75, 125, 125, true));
        LuckyRollTarget target = LuckyRollTarget.pick(random, 100, 0, 100, 100, -20, -20, 0, 20, true);
        assertNotNull(target);
        assertEquals(0, target.x(), .000001);
        assertEquals(0, target.z(), .000001);
        assertEquals("West", target.direction());
        assertEquals(LuckyRollTarget.Rarity.COMMON, target.rarity());
    }
}
