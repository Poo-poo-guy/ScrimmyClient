package com.scrimmy.client.cave;

import com.scrimmy.client.trail.TrailMath;
import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;

/** Worker-owned caches and graph analysis. It never reads a live Minecraft level. */
public final class CaveAnalysis {
    public record Candidate(long point, int matches, double score) {}
    public record Request(CaveScanner.Area area, int passage, int minimumLength, int limit,
                          double x, double y, double z, long[] anchors, int anchorMask) {}

    private record Cached(CaveGeometry.Local local, CaveGeometry.Clearance clearance) {}
    private Map<Long, Cached> cache = new HashMap<>();
    private short[] distances = new short[0];
    private final IntArrayList queue = new IntArrayList();

    public List<Candidate> analyze(Request request) {
        var area = request.area;
        int side = area.side(), height = area.height(), volume = height * 256;
        var snapshots = area.chunks();
        var local = new CaveGeometry.Local[snapshots.length];
        var clear = new CaveGeometry.Clearance[snapshots.length];
        var sources = new CaveScanner.Snapshot[9];
        var neighbors = new CaveGeometry.Local[9];
        int[] base = new int[snapshots.length];
        int[] flood = new int[volume];
        int labels = 1;
        for (int i = 0; i < snapshots.length; i++) {
            checkCancelled();
            if (snapshots[i] == null) continue;
            var cached = cache.get(key(area, i));
            CaveGeometry.neighbors(snapshots, i, side, sources);
            local[i] = cached != null && Arrays.equals(cached.local.sources(), sources)
                    ? cached.local : CaveGeometry.label(sources, height, flood);
            base[i] = labels;
            labels += local[i].count();
        }
        Map<Long, Cached> next = new HashMap<>();
        short[] xPass = new short[height * (16 + request.passage - 1)], zPass = new short[height * 16];
        for (int i = 0; i < local.length; i++) {
            checkCancelled();
            if (local[i] == null) continue;
            long key = key(area, i);
            var cached = cache.get(key);
            CaveGeometry.neighbors(local, i, side, neighbors);
            clear[i] = cached != null && cached.clearance.size() == request.passage &&
                    Arrays.equals(cached.clearance.sources(), neighbors) ? cached.clearance
                    : CaveGeometry.clearance(neighbors, request.passage, height, xPass, zPass);
            next.put(key, new Cached(local[i], clear[i]));
        }
        cache = next;

        // Join the per-chunk air/liquid components across matching face cells.
        int[] parent = new int[labels];
        boolean[] frontier = new boolean[labels];
        int[] adjacent = new int[local.length * 4];
        for (int i = 0; i < labels; i++) parent[i] = i;
        for (int i = 0; i < local.length; i++) {
            if (local[i] == null) continue;
            for (int direction = 0; direction < 4; direction++) {
                int neighbor = CaveGeometry.neighbor(i, side, CaveGeometry.DX[direction], CaveGeometry.DZ[direction]);
                adjacent[i * 4 + direction] = neighbor >= 0 && local[neighbor] != null ? neighbor : -1;
                if (neighbor >= 0 && local[neighbor] != null) {
                    if ((direction & 1) != 0) joinFaces(local, base, parent, i, neighbor, direction, volume);
                } else if ((area.loadedFaces()[i] & 1 << direction) == 0) {
                    flagFace(local[i].labels(), base[i], frontier, direction, volume);
                }
            }
        }
        for (int i = 1; i < labels; i++) if (frontier[i]) frontier[root(parent, i)] = true;

        int[] matches = new int[labels];
        int[] anchors = new int[request.anchors.length];
        Arrays.fill(anchors, -1);
        for (int i = 0; i < anchors.length; i++) {
            if ((request.anchorMask & 1 << i) == 0) continue;
            long point = request.anchors[i];
            int x = TrailMath.x(point), y = TrailMath.y(point) - area.bottom(), z = TrailMath.z(point);
            int cx = (x >> 4) - area.minX(), cz = (z >> 4) - area.minZ();
            if (cx < 0 || cx >= side || cz < 0 || cz >= side || y < 0 || y >= height) continue;
            int chunk = cz * side + cx;
            if (local[chunk] == null) continue;
            int node = y * 256 + (z & 15) * 16 + (x & 15), label = local[chunk].labels()[node];
            if (label == 0) continue;
            matches[root(parent, base[chunk] + label - 1)] |= 1 << i;
            anchors[i] = chunk * volume + node;
        }

        int nodes = local.length * volume;
        if (distances.length < nodes) distances = new short[nodes];
        else Arrays.fill(distances, 0, nodes, (short) 0);
        Candidate[] bestByCave = new Candidate[labels];
        var graph = new FlightGraph(area, clear, adjacent, volume);
        for (int chunk = 0; chunk < clear.length; chunk++) {
            checkCancelled();
            if (clear[chunk] == null) continue;
            short[] rows = clear[chunk].rows();
            for (int row = 0; row < rows.length; row++) {
                int bits = rows[row] & 0xffff;
                while (bits != 0) {
                    int offset = row * 16 + Integer.numberOfTrailingZeros(bits), node = chunk * volume + offset;
                    bits &= bits - 1;
                    if (distances[node] != 0) continue;
                    int label = root(parent, base[chunk] + local[chunk].labels()[offset] - 1);
                    Candidate candidate = graph.route(node, request, anchors, matches[label], frontier[label]);
                    if (candidate == null) continue;
                    Candidate current = bestByCave[label];
                    if (current == null || candidate.score > current.score) bestByCave[label] = candidate;
                }
            }
        }
        List<Candidate> ranked = new ArrayList<>();
        for (Candidate candidate : bestByCave) if (candidate != null) ranked.add(candidate);
        ranked.sort(Comparator.comparingDouble(Candidate::score).reversed().thenComparingLong(Candidate::point));
        return List.copyOf(ranked.subList(0, Math.min(request.limit, ranked.size())));
    }

    private static long key(CaveScanner.Area area, int index) {
        return TrailMath.chunk(area.minX() + index % area.side(), area.minZ() + index / area.side());
    }

    private static void joinFaces(CaveGeometry.Local[] local, int[] base, int[] parent,
                                  int from, int to, int direction, int volume) {
        int[] a = local[from].labels(), b = local[to].labels();
        for (int line = 0; line < volume / 16; line++) {
            int left = a[faceCell(direction, line)], right = b[faceCell(direction ^ 1, line)];
            if (left != 0 && right != 0) {
                int first = root(parent, base[from] + left - 1), second = root(parent, base[to] + right - 1);
                parent[Math.max(first, second)] = Math.min(first, second);
            }
        }
    }

    private static void flagFace(int[] labels, int base, boolean[] frontier, int direction, int volume) {
        for (int line = 0; line < volume / 16; line++) {
            int label = labels[faceCell(direction, line)];
            if (label != 0) frontier[base + label - 1] = true;
        }
    }

    private static int faceCell(int direction, int line) {
        return switch (direction) {
            case 0 -> line * 16;
            case 1 -> line * 16 + 15;
            case 2 -> (line >> 4) * 256 + (line & 15);
            default -> (line >> 4) * 256 + 240 + (line & 15);
        };
    }

    private static int root(int[] parent, int node) {
        while (parent[node] != node) {
            parent[node] = parent[parent[node]];
            node = parent[node];
        }
        return node;
    }

    private static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
    }

    private final class FlightGraph {
        private final CaveScanner.Area area;
        private final CaveGeometry.Clearance[] clear;
        private final int[] adjacent;
        private final int volume;

        FlightGraph(CaveScanner.Area area, CaveGeometry.Clearance[] clear, int[] adjacent, int volume) {
            this.area = area;
            this.clear = clear;
            this.adjacent = adjacent;
            this.volume = volume;
        }

        Candidate route(int seed, Request request, int[] anchors, int matches, boolean frontier) {
            int farthest = walk(seed, false);
            int nearest = seed, minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
            int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
            double closest = Double.POSITIVE_INFINITY;
            for (int i = 0; i < queue.size(); i++) {
                int node = queue.getInt(i), chunk = node / volume, offset = node % volume;
                int x = x(chunk, offset), z = z(chunk, offset);
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minZ = Math.min(minZ, z);
                maxZ = Math.max(maxZ, z);
                double cost = anchorCost(request, x, area.bottom() + offset / 256, z);
                if (cost < closest) {
                    closest = cost;
                    nearest = node;
                }
            }
            // Prefer a previous point when the next closest point is only marginally nearer.
            double keepCost = Math.pow(Math.sqrt(closest) + 2, 2);
            for (int i = 0; i < anchors.length; i++) {
                int node = anchors[i];
                if (node < 0 || distances[node] <= 0) continue;
                int chunk = node / volume, offset = node % volume;
                double cost = anchorCost(request, x(chunk, offset), area.bottom() + offset / 256, z(chunk, offset));
                if (cost < keepCost) {
                    nearest = node;
                    keepCost = cost;
                }
            }
            int endpoint = walk(farthest, true);
            int steps = -distances[endpoint] - 1;
            int dx = x(farthest / volume, farthest % volume) - x(endpoint / volume, endpoint % volume);
            int dy = (farthest % volume) / 256 - (endpoint % volume) / 256;
            int dz = z(farthest / volume, farthest % volume) - z(endpoint / volume, endpoint % volume);
            // Discount grid steps that would be diagonal in an open room while keeping the
            // extra travel imposed by winding passages.
            int directSteps = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
            double length = Math.sqrt((double) dx * dx + (double) dy * dy + (double) dz * dz) + .85 * (steps - directSteps);
            // A vertical shaft alone gives neither horizontal travel nor an elytra route.
            if (length < request.minimumLength || maxX - minX + maxZ - minZ < request.minimumLength / 3) return null;
            int chunk = nearest / volume, offset = nearest % volume;
            long point = TrailMath.key(x(chunk, offset), area.bottom() + offset / 256, z(chunk, offset));
            double score = length + (frontier ? 18 : 0) + (matches != 0 ? 5 : 0) - .22 * Math.sqrt(closest);
            return new Candidate(point, matches, score);
        }

        private int x(int chunk, int offset) { return (area.minX() + chunk % area.side()) * 16 + (offset & 15); }
        private int z(int chunk, int offset) { return (area.minZ() + chunk / area.side()) * 16 + (offset >> 4 & 15); }

        private double anchorCost(Request request, int x, int y, int z) {
            double dx = x + .5 - request.x, dy = y + .5 - request.y, dz = z + .5 - request.z;
            double squared = dx * dx + dy * dy + dz * dz;
            return squared < 25 ? 50 - squared : squared;
        }

        private int walk(int seed, boolean second) {
            queue.clear();
            queue.add(seed);
            distances[seed] = (short) (second ? -1 : 1);
            for (int head = 0; head < queue.size(); head++) {
                if ((head & 4095) == 0) checkCancelled();
                int node = queue.getInt(head), chunk = node / volume, offset = node % volume;
                int x = offset & 15, z = offset >> 4 & 15;
                int distance = Math.min(Short.MAX_VALUE, Math.abs(distances[node]) + 1);
                short next = (short) (second ? -distance : distance);
                int side = adjacent[chunk * 4];
                if (x != 0) visit(chunk, offset - 1, next);
                else if (side >= 0) visit(side, offset + 15, next);
                side = adjacent[chunk * 4 + 1];
                if (x != 15) visit(chunk, offset + 1, next);
                else if (side >= 0) visit(side, offset - 15, next);
                side = adjacent[chunk * 4 + 2];
                if (z != 0) visit(chunk, offset - 16, next);
                else if (side >= 0) visit(side, offset + 240, next);
                side = adjacent[chunk * 4 + 3];
                if (z != 15) visit(chunk, offset + 16, next);
                else if (side >= 0) visit(side, offset - 240, next);
                if (offset >= 256) visit(chunk, offset - 256, next);
                if (offset + 256 < volume) visit(chunk, offset + 256, next);
            }
            return queue.getInt(queue.size() - 1);
        }

        private void visit(int chunk, int offset, short next) {
            int node = chunk * volume + offset;
            if (next < 0 ? distances[node] <= 0 : distances[node] != 0 ||
                    (clear[chunk].rows()[offset >> 4] & 1 << (offset & 15)) == 0) return;
            distances[node] = next;
            queue.add(node);
        }
    }
}
