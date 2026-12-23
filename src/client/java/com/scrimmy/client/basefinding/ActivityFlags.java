package com.scrimmy.client.basefinding;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Counts distinct positions changed during a rolling window on the client thread. */
public final class ActivityFlags {
    public static final long WINDOW_NANOS = TimeUnit.SECONDS.toNanos(10);
    private static final int MAX_POSITIONS = 8192;
    private static final Direction[] NEIGHBORS = Direction.values();
    private static final Direction[] AXES = {Direction.EAST, Direction.UP, Direction.SOUTH};

    public enum Mode { EAGER, BALANCED, CAREFUL }

    public enum Kind {
        REDSTONE("redstone"),
        REMOVED("removed"),
        PLACED("placement"),
        FLUID("fluid"),
        OTHER("other");

        private final String label;

        Kind(String label) { this.label = label; }
    }

    public record Summary(int chunkX, int chunkZ, int flags, Kind majority, long lastActivity) {
        public String label() {
            String count = flags + (flags == 1 ? " flag" : " flags");
            return count + " - " + (majority == null ? "mixed" : majority.label);
        }
    }

    private final LinkedHashMap<Long, Change> changes = new LinkedHashMap<>();

    public void record(BlockPos pos, Kind kind, long now) {
        if (pos.getY() >= 0) return;
        changes.putLast(pos.asLong(), new Change(kind, now));
        if (changes.size() > MAX_POSITIONS) changes.pollFirstEntry();
    }

    public void clear() { changes.clear(); }

    public List<Summary> summarize(Mode mode, long now) {
        while (!changes.isEmpty() && now - changes.firstEntry().getValue().time >= WINDOW_NANOS) {
            changes.pollFirstEntry();
        }
        Map<Long, ChunkActivity> chunks = new HashMap<>();
        changes.forEach((pos, change) ->
                chunks.computeIfAbsent(chunkKey(pos), key -> new ChunkActivity()).count(change));

        if (mode == Mode.BALANCED) {
            for (long pos : changes.keySet()) {
                int neighbors = 0;
                for (Direction direction : NEIGHBORS) {
                    if (changes.containsKey(BlockPos.offset(pos, direction))) neighbors++;
                }
                if (neighbors < 2) continue;
                chunks.get(chunkKey(pos)).qualifies = true;
                for (Direction direction : NEIGHBORS) {
                    mark(chunks, BlockPos.offset(pos, direction));
                }
            }
        } else if (mode == Mode.CAREFUL) {
            changes.forEach((pos, change) -> {
                if (change.kind == Kind.FLUID || change.kind == Kind.OTHER) return;
                for (Direction axis : AXES) {
                    long before = BlockPos.offset(pos, axis.getOpposite());
                    long after = BlockPos.offset(pos, axis);
                    Change first = changes.get(before), last = changes.get(after);
                    if (first == null || last == null || first.kind != change.kind || last.kind != change.kind) continue;
                    chunks.get(chunkKey(pos)).qualifies = true;
                    mark(chunks, before);
                    mark(chunks, after);
                }
            });
        }

        List<Summary> result = new ArrayList<>();
        chunks.forEach((key, chunk) -> {
            if (mode == Mode.EAGER || chunk.qualifies) {
                result.add(new Summary(ChunkPos.getX(key), ChunkPos.getZ(key), chunk.total, chunk.majority, chunk.lastActivity));
            }
        });
        return result;
    }

    private void mark(Map<Long, ChunkActivity> chunks, long pos) {
        if (changes.containsKey(pos)) chunks.get(chunkKey(pos)).qualifies = true;
    }

    private static long chunkKey(long pos) {
        return ChunkPos.asLong(BlockPos.getX(pos) >> 4, BlockPos.getZ(pos) >> 4);
    }

    private record Change(Kind kind, long time) {}

    private static final class ChunkActivity {
        private final int[] counts = new int[Kind.values().length];
        private int total;
        private Kind majority;
        private boolean qualifies;
        private long lastActivity = Long.MIN_VALUE;

        void count(Change change) {
            Kind kind = change.kind;
            lastActivity = Math.max(lastActivity, change.time);
            total++;
            if (++counts[kind.ordinal()] > total / 2) {
                majority = kind;
            } else if (majority != null && counts[majority.ordinal()] <= total / 2) {
                majority = null;
            }
        }
    }
}
