package com.scrimmy.client.packetlab;

import java.util.Arrays;

final class SideChannelAnalysis {
    static final int LCG_STEP_LIMIT = 4_000_000;
    private static final long MULTIPLIER = 0x5DEECE66DL;
    private static final long ADDEND = 0xBL;
    private static final long MASK = (1L << 48) - 1;

    private SideChannelAnalysis() {}

    record Fit(double slope, double correlation) {
        double rSquared() { return correlation * correlation; }
    }

    record Trend(double increasing, double medianDelta, double maxDelta, double deltaTimeCorrelation, Fit clock) {}

    static Trend trend(long[] times, double[] values) {
        int count = values.length - 1;
        var clock = new Regression();
        var deltas = new Regression();
        double[] gaps = new double[count];
        int increasing = 0;
        for (int i = 0; i < values.length; i++) {
            clock.add(times[i] - times[0], values[i]);
            if (i == 0) continue;
            double gap = values[i] - values[i - 1];
            gaps[i - 1] = gap;
            if (gap > 0) increasing++;
            deltas.add(times[i] - times[i - 1], gap);
        }
        Arrays.sort(gaps);
        return new Trend((double) increasing / count, median(gaps), gaps[count - 1],
                deltas.fit().correlation(), clock.fit());
    }

    static double median(double[] sorted) {
        return sorted[sorted.length / 2] / 2 + sorted[(sorted.length - 1) / 2] / 2;
    }

    static final class Regression {
        private int count;
        private double meanX, meanY, varianceX, varianceY, covariance;

        void add(double x, double y) {
            count++;
            double dx = x - meanX;
            double dy = y - meanY;
            meanX += dx / count;
            meanY += dy / count;
            varianceX += dx * (x - meanX);
            varianceY += dy * (y - meanY);
            covariance += dx * (y - meanY);
        }

        Fit fit() {
            if (varianceX <= 0 || varianceY <= 0) return new Fit(0, 0);
            double correlation = covariance / Math.sqrt(varianceX) / Math.sqrt(varianceY);
            return new Fit(covariance / varianceX, Math.clamp(correlation, -1.0, 1.0));
        }
    }

    record Lcg(int pairs, int reachable, double median, int p90, int max, double skippedPerSecond, int mixedPairs) {
        double fraction() { return pairs == 0 ? 0 : (double) reachable / pairs; }
    }

    static Lcg lcg(long[] values, long[] times) {
        int pairs = Math.max(0, values.length - 1);
        int[] skipped = new int[pairs];
        int reachable = 0, mixed = 0;
        long totalSkipped = 0, elapsed = 0;
        long previous = values.length == 0 ? -1 : recoverFirstState(values[0]);
        for (int i = 1; i < values.length; i++) {
            long current = recoverFirstState(values[i]);
            if (previous != -1 && current != -1) {
                int steps = stepsBetween(next(previous), current, LCG_STEP_LIMIT);
                if (steps > 0) {
                    int calls = (steps - 1) / 2;
                    skipped[reachable++] = calls;
                    totalSkipped += calls;
                    elapsed += Math.max(0, times[i] - times[i - 1]);
                    if ((steps & 1) == 0) mixed++;
                }
            }
            previous = current;
        }
        if (reachable == 0) return new Lcg(pairs, 0, 0, 0, 0, 0, 0);
        Arrays.sort(skipped, 0, reachable);
        double median = (skipped[reachable / 2] + skipped[(reachable - 1) / 2]) / 2.0;
        int p90 = skipped[(int) Math.ceil(reachable * 0.9) - 1];
        return new Lcg(pairs, reachable, median, p90, skipped[reachable - 1],
                elapsed > 0 ? totalSkipped * 1e9 / elapsed : 0, mixed);
    }

    private static long next(long state) {
        return (state * MULTIPLIER + ADDEND) & MASK;
    }

    private static long recoverFirstState(long value) {
        int second = (int) value;
        // nextLong adds a signed int. Remove it before reading the high word.
        long base = ((value - second) >>> 32) << 16;
        for (long state = base; state < base + (1 << 16); state++) {
            if ((int) (next(state) >>> 16) == second) return state;
        }
        return -1;
    }

    static int stepsBetween(long source, long target, int limit) {
        long multiplier = MULTIPLIER, addend = ADDEND;
        int steps = 0;
        // Modulo 2^n this LCG has period 2^n. Jumping 2^n steps preserves the
        // lower n bits and flips bit n. Match the target's state from low bits up.
        for (long jump = 1; jump <= limit; jump <<= 1) {
            if (((source ^ target) & jump) != 0) {
                source = (source * multiplier + addend) & MASK;
                steps += jump;
            }
            addend = (addend * (multiplier + 1)) & MASK;
            multiplier = (multiplier * multiplier) & MASK;
        }
        return source == target && steps > 0 && steps <= limit ? steps : -1;
    }
}
