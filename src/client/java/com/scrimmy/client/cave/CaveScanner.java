package com.scrimmy.client.cave;

import com.scrimmy.client.trail.TrailMath;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/** Copies live blocks on the client thread. Published row masks are immutable. */
public final class CaveScanner {
    private static final long BUDGET_NANOS = 850_000;
    private static final int ROWS_PER_TICK = 1536;

    record Snapshot(int x, int z, int bottom, short[] open, short[] dry, short[] rock) {}
    public record Area(int minX, int minZ, int side, int bottom, int height, Snapshot[] chunks, byte[] loadedFaces) {}

    private static final class Entry {
        final LevelChunk chunk;
        Snapshot snapshot;
        int revision;
        boolean dirty = true;

        Entry(LevelChunk chunk) { this.chunk = chunk; }
    }

    private static final class Copy {
        final Entry entry;
        final int revision;
        final Snapshot snapshot;
        final short[] roof = new short[16];
        int row;

        Copy(Entry entry) {
            this.entry = entry;
            this.revision = entry.revision;
            LevelChunk chunk = entry.chunk;
            int rows = chunk.getHeight() * 16;
            snapshot = new Snapshot(chunk.getPos().x, chunk.getPos().z, chunk.getMinY(),
                    new short[rows], new short[rows], new short[rows]);
            row = rows - 1;
        }

        void copyRow() {
            int y = row >> 4, z = row & 15;
            LevelChunkSection section = entry.chunk.getSections()[y >> 4];
            if (section.hasOnlyAir()) {
                snapshot.open[row] = snapshot.dry[row] = roof[z];
            } else {
                int air = 0, fluid = 0, solid = 0;
                for (int x = 0; x < 16; x++) {
                    var state = section.getBlockState(x, y & 15, z);
                    if (state.isAir()) air |= 1 << x;
                    else if (state.is(Blocks.WATER) || state.is(Blocks.LAVA)) fluid |= 1 << x;
                    else if (state.canOcclude()) solid |= 1 << x;
                }
                int coveredAir = air & roof[z];
                snapshot.dry[row] = (short) coveredAir;
                snapshot.open[row] = (short) (coveredAir | fluid);
                snapshot.rock[row] = (short) solid;
                roof[z] |= (short) solid;
            }
            row--;
        }
    }

    private final Long2ObjectOpenHashMap<Entry> entries = new Long2ObjectOpenHashMap<>();
    private final LongLinkedOpenHashSet queue = new LongLinkedOpenHashSet();
    private ClientLevel world;
    private Copy copying;
    private int centerX, centerZ, range = -1;
    private boolean changed;

    public void reset(ClientLevel level) {
        world = level;
        entries.clear();
        queue.clear();
        copying = null;
        range = -1;
        changed = true;
    }

    public void load(ClientLevel level, LevelChunk chunk) {
        if (world != level || range < 0) return;
        int x = chunk.getPos().x, z = chunk.getPos().z;
        if (inRange(x, z, range + 1)) changed = true;
        if (inRange(x, z, range)) track(chunk, true);
        else if (entries.containsKey(chunk.getPos().toLong())) track(chunk, true);
    }

    public void unload(ClientLevel level, LevelChunk chunk) {
        if (world != level || range < 0) return;
        long key = chunk.getPos().toLong();
        Entry entry = entries.get(key);
        if (entry != null && entry.chunk == chunk) {
            entries.remove(key);
            queue.remove(key);
            if (copying != null && copying.entry == entry) copying = null;
        }
        if (inRange(chunk.getPos().x, chunk.getPos().z, range + 1)) changed = true;
    }

    public void changed(ClientLevel level, LevelChunk chunk) {
        if (world != level || range < 0) return;
        long key = chunk.getPos().toLong();
        Entry entry = entries.get(key);
        if (entry == null || entry.chunk != chunk) return;
        entry.revision++;
        entry.dirty = true;
        if (inRange(chunk.getPos().x, chunk.getPos().z, range)) queue.add(key);
    }

    public void tick(int x, int z, int radius) {
        long deadline = System.nanoTime() + BUDGET_NANOS;
        if (x != centerX || z != centerZ || radius != range) {
            centerX = x;
            centerZ = z;
            range = radius;
            changed = true;
            queue.clear();
            if (copying != null && !inRange(copying.snapshot.x, copying.snapshot.z, range)) copying = null;
            // Newly visible terrain gets sampled nearest-first, without asking the server for chunks.
            for (int ring = 0; ring <= range; ring++) {
                for (int dz = -ring; dz <= ring; dz++) for (int dx = -ring; dx <= ring; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
                    LevelChunk chunk = loaded(x + dx, z + dz);
                    if (chunk != null) track(chunk, false);
                }
            }
        }
        for (int rows = 0; rows < ROWS_PER_TICK; rows += 16) {
            if (System.nanoTime() >= deadline && rows != 0) break;
            if (copying == null) {
                if (queue.isEmpty()) break;
                Entry entry = entries.get(queue.removeFirstLong());
                if (!entry.dirty) continue;
                copying = new Copy(entry);
            }
            for (int i = 0; i < 16 && copying.row >= 0; i++) copying.copyRow();
            if (copying.row >= 0) continue;
            Entry entry = copying.entry;
            long key = entry.chunk.getPos().toLong();
            if (entry.revision == copying.revision) {
                entry.snapshot = copying.snapshot;
                entry.dirty = false;
                changed = true;
                queue.remove(key);
            } else {
                queue.add(key);
            }
            copying = null;
        }
    }

    public boolean hasChanges() { return changed; }

    public Area area() {
        changed = false;
        int side = 2 * range + 1, minX = centerX - range, minZ = centerZ - range;
        Snapshot[] chunks = new Snapshot[side * side];
        byte[] faces = new byte[chunks.length];
        // Include pending chunks in the loaded mask. Only truly missing neighbors earn a frontier bonus.
        for (int z = 0; z < side; z++) for (int x = 0; x < side; x++) {
            int bx = minX + x, bz = minZ + z, index = z * side + x;
            Entry entry = entries.get(TrailMath.chunk(bx, bz));
            if (entry == null || entry.snapshot == null) continue;
            chunks[index] = entry.snapshot;
            for (int direction = 0; direction < 4; direction++) {
                if (loaded(bx + CaveGeometry.DX[direction], bz + CaveGeometry.DZ[direction]) != null)
                    faces[index] |= (byte) (1 << direction);
            }
        }
        return new Area(minX, minZ, side, world.getMinY(), world.getHeight(), chunks, faces);
    }

    private void track(LevelChunk chunk, boolean refreshed) {
        long key = chunk.getPos().toLong();
        Entry entry = entries.get(key);
        if (entry == null || entry.chunk != chunk) {
            if (copying != null && copying.entry == entry) copying = null;
            Entry replacement = new Entry(chunk);
            if (entry != null) replacement.snapshot = entry.snapshot;
            entries.put(key, replacement);
            entry = replacement;
        } else if (refreshed) {
            entry.revision++;
            entry.dirty = true;
        }
        if (entry.dirty && inRange(chunk.getPos().x, chunk.getPos().z, range) &&
                (copying == null || copying.entry != entry)) queue.add(key);
    }

    private boolean inRange(int x, int z, int radius) {
        return Math.abs(x - centerX) <= radius && Math.abs(z - centerZ) <= radius;
    }

    private LevelChunk loaded(int x, int z) {
        return world.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
    }

}
