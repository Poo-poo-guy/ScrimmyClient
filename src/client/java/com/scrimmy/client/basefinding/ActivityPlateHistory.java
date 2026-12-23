package com.scrimmy.client.basefinding;

import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.LongPredicate;

/** Display-only snapshots of chunks that passed the detector. */
public final class ActivityPlateHistory {
    public static final long UNTIL_LEAVE = Long.MAX_VALUE;
    public static final long FADE_NANOS = TimeUnit.SECONDS.toNanos(1);
    public static final int MAX_VISIBLE = 128;
    static final int MAX_RETAINED = 256;

    public record Display(ActivityFlags.Summary summary, String age, long fadeAt) {
        public static float opacity(long now, long fadeAt) {
            if (fadeAt == UNTIL_LEAVE || now - fadeAt <= 0) return 1f;
            float progress = Math.min(1f, (float) (now - fadeAt) / FADE_NANOS);
            return 1f - progress * progress * (3f - 2f * progress);
        }
    }

    private static final class Entry {
        ActivityFlags.Summary snapshot;
        ActivityFlags.Summary live;
        Entry(ActivityFlags.Summary summary) { snapshot = summary; }
    }

    private final Map<Long, Entry> entries = new HashMap<>();

    public void clear() { entries.clear(); }

    public List<Display> refresh(List<ActivityFlags.Summary> qualified, long now, long hold,
                                 int px, int pz, int range, LongPredicate loaded) {
        for (Entry entry : entries.values()) entry.live = null;
        for (var summary : qualified) {
            int dx = summary.chunkX() - px, dz = summary.chunkZ() - pz;
            long key = ChunkPos.asLong(summary.chunkX(), summary.chunkZ());
            if (!loaded.test(key) || hold == UNTIL_LEAVE && !inRange(dx, dz, range)) continue;
            Entry entry = entries.computeIfAbsent(key, ignored -> new Entry(summary));
            if (summary.lastActivity() > entry.snapshot.lastActivity()) entry.snapshot = summary;
            entry.live = summary;
        }

        entries.values().removeIf(entry -> {
            var snapshot = entry.snapshot;
            if (hold == UNTIL_LEAVE)
                return !inRange(snapshot.chunkX() - px, snapshot.chunkZ() - pz, range);
            return now - snapshot.lastActivity() >= hold + FADE_NANOS;
        });
        if (entries.size() > MAX_RETAINED) {
            var ordered = new ArrayList<>(entries.entrySet());
            ordered.sort(Comparator.comparingLong(entry -> entry.getValue().snapshot.lastActivity()));
            for (int i = 0, drop = ordered.size() - MAX_RETAINED; i < drop; i++) {
                entries.remove(ordered.get(i).getKey());
            }
        }

        var visible = new ArrayList<Entry>();
        entries.forEach((key, entry) -> {
            var snapshot = entry.snapshot;
            if ((entry.live != null || inRange(snapshot.chunkX() - px, snapshot.chunkZ() - pz, range)) && loaded.test(key))
                visible.add(entry);
        });
        visible.sort(Comparator.<Entry>comparingInt(entry -> entry.live == null ? 1 : 0)
                .thenComparingLong(entry -> entry.live == null ? now - entry.snapshot.lastActivity() : 0)
                .thenComparingLong(entry -> {
                    long dx = (long) entry.snapshot.chunkX() - px, dz = (long) entry.snapshot.chunkZ() - pz;
                    return dx * dx + dz * dz;
                }));
        return visible.stream().limit(MAX_VISIBLE).map(entry -> {
            long last = entry.snapshot.lastActivity();
            long age = now - last;
            return new Display(entry.live != null ? entry.live : entry.snapshot,
                    age >= ActivityFlags.WINDOW_NANOS ? formatAge(age) : "",
                    hold == UNTIL_LEAVE ? UNTIL_LEAVE : last + hold);
        }).toList();
    }

    private static boolean inRange(int dx, int dz, int range) {
        return ChunkTrackingView.isInViewDistance(0, 0, range, dx, dz);
    }

    private static String formatAge(long age) {
        long seconds = TimeUnit.NANOSECONDS.toSeconds(age);
        return (seconds < 60 ? seconds + "s" : seconds / 60 + "m") + " ago";
    }
}
