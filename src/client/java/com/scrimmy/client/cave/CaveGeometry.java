package com.scrimmy.client.cave;

import com.scrimmy.client.trail.TunnelAnalysis;

import java.util.Arrays;

/** Chunk-local geometry, with one chunk of neighbors available along each horizontal axis. */
final class CaveGeometry {
    static final int[] DX = {-1, 1, 0, 0};
    static final int[] DZ = {0, 0, -1, 1};
    private static final int MAX_TUNNEL_SIDE = 12;
    private static final int TUNNEL_RUN = TunnelAnalysis.DEFAULT_MINIMUM_LENGTH;
    private static final int ROW_MASK = 0xffff;

    record Local(CaveScanner.Snapshot[] sources, short[] dry, int[] labels, int count) {}
    record Clearance(Local[] sources, int size, short[] rows) {}

    private CaveGeometry() {}

    static int neighbor(int index, int side, int dx, int dz) {
        int x = index % side + dx, z = index / side + dz;
        return x < 0 || z < 0 || x >= side || z >= side ? -1 : z * side + x;
    }

    static <T> void neighbors(T[] grid, int index, int side, T[] result) {
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            int neighbor = neighbor(index, side, dx, dz);
            result[(dz + 1) * 3 + dx + 1] = neighbor < 0 ? null : grid[neighbor];
        }
    }

    static Local label(CaveScanner.Snapshot[] sources, int height, int[] queue) {
        short[] removed = new short[height * 16];
        removeTunnels(sources, removed, height, true);
        removeTunnels(sources, removed, height, false);
        short[] dry = sources[4].dry().clone();
        short[] open = sources[4].open();
        int[] labels = new int[height * 256];
        int count = 0;
        for (int row = 0; row < open.length; row++) {
            dry[row] &= (short) ~removed[row];
            int bits = open[row] & ~removed[row] & ROW_MASK;
            while (bits != 0) {
                int seed = row * 16 + Integer.numberOfTrailingZeros(bits);
                bits &= bits - 1;
                if (labels[seed] != 0) continue;
                count++;
                labels[seed] = count;
                queue[0] = seed;
                int end = 1;
                for (int head = 0; head < end; head++) {
                    int node = queue[head], x = node & 15, z = node >> 4 & 15;
                    if (x != 0) end = visit(node - 1, count, open, removed, labels, queue, end);
                    if (x != 15) end = visit(node + 1, count, open, removed, labels, queue, end);
                    if (z != 0) end = visit(node - 16, count, open, removed, labels, queue, end);
                    if (z != 15) end = visit(node + 16, count, open, removed, labels, queue, end);
                    if (node >= 256) end = visit(node - 256, count, open, removed, labels, queue, end);
                    if (node + 256 < labels.length) end = visit(node + 256, count, open, removed, labels, queue, end);
                }
            }
        }
        return new Local(sources.clone(), dry, labels, count);
    }

    private static int visit(int node, int label, short[] open, short[] removed, int[] labels, int[] queue, int end) {
        if (labels[node] == 0 && ((open[node >> 4] & ~removed[node >> 4]) & 1 << (node & 15)) != 0) {
            labels[node] = label;
            queue[end++] = node;
        }
        return end;
    }

    /** DrillTrail's repeated, wall-supported cross sections, widened to exact rectangular cuts. */
    private static void removeTunnels(CaveScanner.Snapshot[] sources, short[] removed, int height, boolean alongX) {
        if (Arrays.mismatch(sources[4].dry(), removed) < 0) return;
        for (int y = 1; y < height - 1; y++) {
            // Include floor corners on the other side of a chunk face when the cut straddles it.
            for (int across = 1 - MAX_TUNNEL_SIDE; across < 16; across++) {
                for (int along = 0; along < 16; along++) {
                    if (!air(sources, alongX, along, across, y) ||
                            !rock(sources, alongX, along, across, y - 1) ||
                            !rock(sources, alongX, along, across - 1, y)) continue;
                    int width = 1, tall = 1;
                    while (width <= MAX_TUNNEL_SIDE && air(sources, alongX, along, across + width, y)) width++;
                    while (tall <= MAX_TUNNEL_SIDE && air(sources, alongX, along, across, y + tall)) tall++;
                    if (width > MAX_TUNNEL_SIDE || tall > MAX_TUNNEL_SIDE || across + width <= 0 ||
                            !slice(sources, alongX, along, across, y, width, tall)) continue;
                    if (along > 0 && slice(sources, alongX, along - 1, across, y, width, tall)) continue;
                    int end = along + 1;
                    while (end < Math.max(16, along + TUNNEL_RUN) &&
                            slice(sources, alongX, end, across, y, width, tall)) end++;
                    int start = along;
                    if (along == 0) {
                        while (end - start < TUNNEL_RUN && slice(sources, alongX, start - 1, across, y, width, tall)) start--;
                    }
                    if (end - start < TUNNEL_RUN) continue;
                    for (int a = along; a < Math.min(end, 16); a++) {
                        for (int b = Math.max(0, across); b < Math.min(16, across + width); b++) {
                            int x = alongX ? a : b, z = alongX ? b : a;
                            for (int dy = 0; dy < tall; dy++) removed[(y + dy) * 16 + z] |= (short) (1 << x);
                        }
                    }
                }
            }
        }
    }

    private static boolean slice(CaveScanner.Snapshot[] sources, boolean alongX, int along, int across, int y, int width, int height) {
        for (int offset = 0; offset < width; offset++) {
            int b = across + offset;
            if (!rock(sources, alongX, along, b, y - 1) || !rock(sources, alongX, along, b, y + height)) return false;
        }
        for (int dy = 0; dy < height; dy++) {
            if (!rock(sources, alongX, along, across - 1, y + dy) ||
                    !rock(sources, alongX, along, across + width, y + dy)) return false;
            for (int dx = 0; dx < width; dx++) if (!air(sources, alongX, along, across + dx, y + dy)) return false;
        }
        return true;
    }

    private static boolean air(CaveScanner.Snapshot[] sources, boolean alongX, int along, int across, int y) {
        return cell(sources, alongX ? along : across, y, alongX ? across : along, false);
    }

    private static boolean rock(CaveScanner.Snapshot[] sources, boolean alongX, int along, int across, int y) {
        return cell(sources, alongX ? along : across, y, alongX ? across : along, true);
    }

    private static boolean cell(CaveScanner.Snapshot[] sources, int x, int y, int z, boolean rock) {
        var source = sources[(z >> 4) * 3 + (x >> 4) + 4];
        if (source == null || y < 0 || y >= source.dry().length / 16) return false;
        short[] rows = rock ? source.rock() : source.dry();
        return (rows[y * 16 + (z & 15)] & 1 << (x & 15)) != 0;
    }

    /** Separable erosion of dry-air rows. A center survives only if its entire clearance cube fits. */
    static Clearance clearance(Local[] sources, int size, int height, short[] xPass, short[] zPass) {
        int low = (size - 1) / 2, high = size / 2, depth = 16 + low + high;
        for (int y = 0; y < height; y++) {
            for (int z = -low; z < 16 + high; z++) {
                int base = (z >> 4) * 3 + 3, row = y * 16 + (z & 15);
                int center = dryRow(sources[base + 1], row);
                int bits = center;
                if (bits != 0) {
                    long wide = (long) dryRow(sources[base + 2], row) << 32 | (long) center << 16 | dryRow(sources[base], row);
                    for (int dx = -low; dx <= high && bits != 0; dx++) bits &= (int) (wide >>> (16 + dx));
                }
                xPass[y * depth + z + low] = (short) bits;
            }
            for (int z = 0; z < 16; z++) {
                int bits = ROW_MASK, start = y * depth + z;
                for (int dz = 0; dz < size && bits != 0; dz++) bits &= xPass[start + dz];
                zPass[y * 16 + z] = (short) bits;
            }
        }
        short[] result = new short[height * 16];
        for (int y = low; y < height - high; y++) for (int z = 0; z < 16; z++) {
            int bits = ROW_MASK;
            for (int dy = -low; dy <= high && bits != 0; dy++) bits &= zPass[(y + dy) * 16 + z];
            result[y * 16 + z] = (short) bits;
        }
        return new Clearance(sources.clone(), size, result);
    }

    private static int dryRow(Local local, int row) { return local == null ? 0 : local.dry()[row] & ROW_MASK; }
}
