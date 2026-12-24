package com.scrimmy.client.packetlab;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SideChannelAnalysisTest {
    @Test void detectsIncrementingCounterAndDeltaCorrelation() {
        var times = new long[]{0, 10, 30, 60, 100};
        var values = new double[]{5, 6, 8, 11, 15};
        var trend = SideChannelAnalysis.trend(times, values);
        assertEquals(1, trend.increasing());
        assertEquals(2.5, trend.medianDelta());
        assertEquals(4, trend.maxDelta());
        assertEquals(1, trend.deltaTimeCorrelation(), 1e-12);
    }

    @Test void fitsClockWithLargeReceiptTimestamps() {
        var times = new long[]{9_000_000_000_000_000L, 9_000_000_020_000_000L, 9_000_000_090_000_000L};
        var clock = SideChannelAnalysis.trend(times, new double[]{500, 520, 590}).clock();
        assertEquals(1e-6, clock.slope(), 1e-15);
        assertEquals(1, clock.rSquared(), 1e-12);
    }

    @Test void findsSkippedLongsAndAnInterveningInt() {
        var random = new Random(0);
        long first = random.nextLong();
        long second = random.nextLong();
        for (int i = 0; i < 15; i++) random.nextLong();
        random.nextInt();
        long third = random.nextLong();
        for (int i = 0; i < 1_999_999; i++) random.nextLong();
        random.nextInt();
        long fourth = random.nextLong();
        for (int i = 0; i < 2_000_000; i++) random.nextLong();
        long outsideLimit = random.nextLong();

        var fit = SideChannelAnalysis.lcg(new long[]{first, second, third, fourth, outsideLimit},
                new long[]{0, 1_000_000_000L, 2_000_000_000L, 3_000_000_000L, 4_000_000_000L});
        assertEquals(4, fit.pairs());
        assertEquals(3, fit.reachable());
        assertEquals(0.75, fit.fraction());
        assertEquals(2, fit.mixedPairs());
        assertEquals(15, fit.median());
        assertEquals(1_999_999, fit.p90());
        assertEquals(1_999_999, fit.max());
        assertEquals(2_000_014 / 3.0, fit.skippedPerSecond(), 1e-9);
    }
}
