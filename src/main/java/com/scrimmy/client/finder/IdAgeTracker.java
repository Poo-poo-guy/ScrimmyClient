package com.scrimmy.client.finder;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Entity IDs count upward, so a mob numbered well below what was already current before its chunk
 * reached this client was loaded earlier, by someone or something else.
 */
public final class IdAgeTracker {
    /** How far before a chunk's arrival the comparison number is taken, to cover slow chunk sending. */
    public static final long LOOKBACK_MS = 30_000;
    private static final int RECENT = 32, MIN_RECENT = 8, SCRAMBLED_GAP = 10_000_000;
    private static final double MERGE_DISTANCE = 128;
    private static final int MAX_SITES = 16;

    public static final class Site {
        public final int key;
        private double minX, maxX, minZ, maxZ, ySum;
        private int count;
        private long lastSeen;

        private Site(int key, double x, double z) {
            this.key = key;
            minX = maxX = x;
            minZ = maxZ = z;
        }

        public double x() { return (minX + maxX) / 2; }
        public double z() { return (minZ + maxZ) / 2; }
        public double y() { return ySum / count; }
        public int count() { return count; }
        public long lastSeen() { return lastSeen; }

        /** A player keeping every mob loaded is within reach of all of them, so a wider spread narrows it down. */
        public double radius(double reach) {
            return Math.max(32, reach - Math.max(maxX - minX, maxZ - minZ) / 2);
        }
    }

    private final ArrayDeque<long[]> highs = new ArrayDeque<>();
    private final ArrayDeque<Integer> recent = new ArrayDeque<>();
    private final Map<Long, Integer> baselines = new HashMap<>();
    private final Set<UUID> seen = new HashSet<>();
    private final List<Site> sites = new ArrayList<>();
    private int high, nextKey;

    public void clear() {
        highs.clear();
        recent.clear();
        baselines.clear();
        seen.clear();
        sites.clear();
        high = 0;
    }

    /** Remembers the newest number about once a second. */
    public void tick(long now) {
        if (high == 0 || !highs.isEmpty() && now - highs.peekLast()[0] < 1000) return;
        highs.addLast(new long[] {now, high});
        // Keep one sample older than the lookback so a comparison is always available.
        while (highs.size() > 1) {
            var first = highs.pollFirst();
            if (highs.peekFirst()[0] > now - LOOKBACK_MS) {
                highs.addFirst(first);
                break;
            }
        }
    }

    /** The first arrival counts: a chunk seen again may have stayed loaded because of this client. */
    public void chunk(long chunk, long now) {
        int baseline = 0;
        for (var sample : highs) {
            if (sample[0] > now - LOOKBACK_MS) break;
            baseline = (int) sample[1];
        }
        baselines.putIfAbsent(chunk, baseline);
    }

    /** True when the IDs are too far apart to have come from one upward counter. */
    public boolean scrambled() {
        if (recent.size() < MIN_RECENT) return false;
        int far = 0, previous = -1;
        for (int id : recent) {
            if (previous >= 0 && Math.abs((long) id - previous) > SCRAMBLED_GAP) far++;
            previous = id;
        }
        return far * 2 > recent.size() - 1;
    }

    /** Returns the site this entity added to, or null when it says nothing. */
    public Site entity(int id, UUID uuid, boolean mob, long chunk, double x, double y, double z,
                       int margin, long now) {
        if (id <= 0 || !seen.add(uuid)) return null;
        recent.addLast(id);
        if (recent.size() > RECENT) recent.removeFirst();
        high = Math.max(high, id);
        if (scrambled()) {
            sites.clear();
            return null;
        }
        int baseline = baselines.getOrDefault(chunk, 0);
        if (!mob || baseline == 0 || id >= baseline - margin) return null;
        Site site = null;
        for (Site candidate : sites) {
            if (Math.hypot(candidate.x() - x, candidate.z() - z) <= MERGE_DISTANCE) site = candidate;
        }
        if (site == null) {
            if (sites.size() == MAX_SITES) sites.removeFirst();
            sites.add(site = new Site(nextKey++, x, z));
        }
        site.minX = Math.min(site.minX, x);
        site.maxX = Math.max(site.maxX, x);
        site.minZ = Math.min(site.minZ, z);
        site.maxZ = Math.max(site.maxZ, z);
        site.ySum += y;
        site.count++;
        site.lastSeen = now;
        return site;
    }

    public void expire(long now, long keep) {
        sites.removeIf(site -> now - site.lastSeen > keep);
    }

    public List<Site> sites() {
        return sites;
    }
}
