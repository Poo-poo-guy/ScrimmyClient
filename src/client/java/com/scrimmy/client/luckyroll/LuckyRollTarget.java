package com.scrimmy.client.luckyroll;

import com.scrimmy.client.theme.RarityColors;

import java.util.Arrays;
import java.util.random.RandomGenerator;

/** A horizontal destination sampled from the part of the requested annulus inside the border. */
public record LuckyRollTarget(double x, double z, double distance, String direction, Rarity rarity) {
    public static final int BORDER_HALF_SIZE = 112_500;
    private static final double TURN = 2 * Math.PI;
    private static final String[] DIRECTIONS = {
            "North", "North-East", "East", "South-East", "South", "South-West", "West", "North-West"
    };
    public enum Rarity {
        PLAIN("", 0, 0), COMMON("Common", RarityColors.COMMON, .20),
        RARE("Rare", RarityColors.RARE, .40), LEGENDARY("Legendary", RarityColors.LEGENDARY, .65);

        public final String label;
        public final int color;
        public final double extraTime;

        Rarity(String label, int color, double extraTime) {
            this.label = label;
            this.color = color;
            this.extraTime = extraTime;
        }
    }

    public static LuckyRollTarget pick(RandomGenerator random, double x, double z, double min, double max,
                                       double left, double top, double right, double bottom, boolean rarities) {
        left = Math.max(left, -BORDER_HALF_SIZE);
        right = Math.min(right, BORDER_HALF_SIZE);
        top = Math.max(top, -BORDER_HALF_SIZE);
        bottom = Math.min(bottom, BORDER_HALF_SIZE);
        if (left >= right || top >= bottom) return null;
        double west = left - x, east = right - x, north = top - z, south = bottom - z;
        double near = Math.max(Math.min(min, max), Math.hypot(Math.clamp(0, west, east), Math.clamp(0, north, south)));
        double far = Math.min(Math.max(min, max), Math.hypot(Math.max(Math.abs(west), Math.abs(east)),
                Math.max(Math.abs(north), Math.abs(south))));
        if (near > far) return null;

        Rarity rarity = Rarity.PLAIN;
        if (rarities && near == far) {
            rarity = Rarity.COMMON;
        } else if (rarities) {
            int weight = random.nextInt(100);
            double middle = near + (far - near) * .5;
            double longRange = near + (far - near) * .85;
            if (weight < 75) { rarity = Rarity.COMMON; far = middle; }
            else if (weight < 95) { rarity = Rarity.RARE; near = middle; far = longRange; }
            else { rarity = Rarity.LEGENDARY; near = longRange; }
        }
        double distance = near + random.nextDouble() * (far - near);
        double angle = chooseAngle(random, distance, west, north, east, south);
        if (!Double.isFinite(angle)) return null;
        double dx = distance * Math.cos(angle), dz = distance * Math.sin(angle);
        return new LuckyRollTarget(Math.clamp(x + dx, left, right), Math.clamp(z + dz, top, bottom),
                distance, direction(bearing(dx, dz)), rarity);
    }

    // Border crossings split the circle into arcs. Sample uniformly across the usable arc lengths.
    private static double chooseAngle(RandomGenerator random, double radius, double left, double top,
                                      double right, double bottom) {
        double[] cuts = new double[10];
        int count = 1;
        count = xCuts(cuts, count, left / radius);
        count = xCuts(cuts, count, right / radius);
        count = zCuts(cuts, count, top / radius);
        count = zCuts(cuts, count, bottom / radius);
        cuts[count++] = TURN;
        Arrays.sort(cuts, 0, count);
        int usable = 0;
        double total = 0;
        for (int i = 1; i < count; i++) {
            double from = cuts[i - 1], to = cuts[i];
            double middle = (from + to) / 2;
            double x = radius * Math.cos(middle), z = radius * Math.sin(middle);
            if (from < to && x >= left && x <= right && z >= top && z <= bottom) {
                total += to - from;
                usable |= 1 << i;
            }
        }
        if (usable == 0) {
            // An exact radius may touch the border only at a tangent or a corner.
            double epsilon = Math.ulp(radius) * 8;
            for (int i = 0; i < count; i++) {
                double x = radius * Math.cos(cuts[i]), z = radius * Math.sin(cuts[i]);
                if (x >= left - epsilon && x <= right + epsilon && z >= top - epsilon && z <= bottom + epsilon) return cuts[i];
            }
            return Double.NaN;
        }
        double offset = random.nextDouble() * total;
        for (int i = 1; i < count; i++) {
            if ((usable & (1 << i)) == 0) continue;
            double length = cuts[i] - cuts[i - 1];
            if (offset < length) return cuts[i - 1] + offset;
            offset -= length;
        }
        // Accumulation can round upward by an ulp at the end of the last usable arc.
        int last = Integer.numberOfTrailingZeros(Integer.highestOneBit(usable));
        return (cuts[last - 1] + cuts[last]) / 2;
    }

    private static int xCuts(double[] cuts, int count, double ratio) {
        if (Math.abs(ratio) > 1) return count;
        double angle = Math.acos(ratio);
        cuts[count++] = angle;
        cuts[count++] = TURN - angle;
        return count;
    }

    private static int zCuts(double[] cuts, int count, double ratio) {
        if (Math.abs(ratio) > 1) return count;
        double angle = Math.asin(ratio);
        cuts[count++] = angle < 0 ? TURN + angle : angle;
        cuts[count++] = Math.PI - angle;
        return count;
    }

    public static String direction(double bearing) {
        return DIRECTIONS[Math.floorMod((int) Math.round(bearing / (Math.PI / 4)), DIRECTIONS.length)];
    }

    public static double bearing(double dx, double dz) { return Math.atan2(dx, -dz); }

    public double distanceFrom(double x, double z) { return Math.hypot(this.x - x, this.z - z); }
}
