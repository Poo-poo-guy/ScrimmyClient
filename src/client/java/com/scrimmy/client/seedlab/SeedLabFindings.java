package com.scrimmy.client.seedlab;

import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

import static com.scrimmy.client.seedlab.SeedLabSample.COLUMNS;
import static com.scrimmy.client.seedlab.SeedLabSample.HEIGHT;
import static com.scrimmy.client.seedlab.SeedLabSample.MIN_Y;
import static com.scrimmy.client.seedlab.SeedLabSample.WIDTH;

record SeedLabFindings(int cavities, int cavityMinY, int cavityMaxY, int shafts, int shaftMaxHeight, String examples) {
    private static final int MIN_SHAFT_HEIGHT = 12;
    private static final int MAX_FOOTPRINT = 3;
    private static final int MAX_EXAMPLES = 5;
    private static final int UNDER_SURFACE = 4;
    private static final int Y_STEP = 2;

    static SeedLabFindings compare(SeedLabSample expected, SeedLabSample actual) {
        var missing = (BitSet) actual.blocks().clone();
        missing.and(expected.blocks());
        if (missing.isEmpty()) return new SeedLabFindings(0, 0, 0, 0, 0, "");

        var examples = new ArrayList<Integer>(MAX_EXAMPLES);
        var runs = shaftRuns(missing);
        measureFootprints(runs);
        if (runs.stream().anyMatch(run -> run.footprint > MAX_FOOTPRINT)) {
            runs = shaftRuns(narrowSections(runs));
            measureFootprints(runs);
        }

        int shafts = 0, maxHeight = 0;
        for (var root : runs) {
            if (root.parent != root || root.footprint > MAX_FOOTPRINT) continue;
            shafts++;
            var longest = root.longest;
            maxHeight = Math.max(maxHeight, longest.height());
            addExample(examples, longest.column * HEIGHT + longest.bottom);
        }

        int cavities = 0, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (int sample = 0; sample < COLUMNS; sample++) {
            int start = SeedLabSample.sampledColumn(sample) * HEIGHT;
            int limit = expected.surface()[sample] - UNDER_SURFACE - MIN_Y;
            // Keep the original lattice and the original four-block surface buffer for cavity_count.
            for (int offset = 0; offset <= limit; offset += Y_STEP) {
                if (!missing.get(start + offset)) continue;
                cavities++;
                minY = Math.min(minY, MIN_Y + offset);
                maxY = Math.max(maxY, MIN_Y + offset);
                addExample(examples, start + offset);
            }
        }
        return new SeedLabFindings(cavities, cavities == 0 ? 0 : minY, cavities == 0 ? 0 : maxY,
                shafts, maxHeight, formatExamples(actual.pos(), examples));
    }

    private static void measureFootprints(List<Run> runs) {
        for (var run : runs) {
            var root = run.root();
            // The runs are ordered by column, so repeated runs in a column count once per group.
            if (root.lastColumn != run.column) {
                root.lastColumn = run.column;
                root.footprint++;
            }
            if (root.longest == null || root.longest.height() < run.height()) root.longest = run;
        }
    }

    private static BitSet narrowSections(List<Run> runs) {
        var candidates = new BitSet(WIDTH * WIDTH * HEIGHT);
        for (var run : runs) {
            int base = run.column * HEIGHT;
            candidates.set(base + run.bottom, base + run.top);
        }
        // Remove the wide layers of a connected run group. This leaves a narrower shaft
        // section above a tall room intact and ignores short columns in a crossing tunnel.
        var component = new int[WIDTH * WIDTH];
        var visited = new int[WIDTH * WIDTH];
        for (int y = 0; y < HEIGHT; y++) {
            for (int column = 0; column < component.length; column++) {
                int size = visit(candidates, visited, component, column, y, 0);
                for (int i = 0; i < size; i++) {
                    int next = component[i];
                    if (next % WIDTH > 0) size = visit(candidates, visited, component, next - 1, y, size);
                    if (next % WIDTH < WIDTH - 1) size = visit(candidates, visited, component, next + 1, y, size);
                    if (next >= WIDTH) size = visit(candidates, visited, component, next - WIDTH, y, size);
                    if (next < component.length - WIDTH)
                        size = visit(candidates, visited, component, next + WIDTH, y, size);
                }
                if (size > MAX_FOOTPRINT) {
                    for (int i = 0; i < size; i++) candidates.clear(component[i] * HEIGHT + y);
                }
            }
        }
        return candidates;
    }

    private static int visit(BitSet candidates, int[] visited, int[] component, int column, int y, int size) {
        if (visited[column] != y + 1 && candidates.get(column * HEIGHT + y)) {
            visited[column] = y + 1;
            component[size++] = column;
        }
        return size;
    }

    private static List<Run> shaftRuns(BitSet missing) {
        var runs = new ArrayList<Run>();
        var columnStarts = new int[WIDTH * WIDTH + 1];
        for (int column = 0; column < WIDTH * WIDTH; column++) {
            int lower = column * HEIGHT;
            int upper = lower + HEIGHT;
            columnStarts[column] = runs.size();
            int bit = missing.nextSetBit(lower);
            while (bit >= 0 && bit < upper) {
                int end = Math.min(upper, missing.nextClearBit(bit));
                if (end - bit >= MIN_SHAFT_HEIGHT) {
                    var run = new Run(column, bit - lower, end - lower);
                    runs.add(run);
                    if (column % WIDTH > 0) joinOverlapping(run, runs, columnStarts, column - 1);
                    if (column >= WIDTH) joinOverlapping(run, runs, columnStarts, column - WIDTH);
                }
                bit = missing.nextSetBit(end);
            }
        }
        return runs;
    }

    private static void joinOverlapping(Run run, List<Run> runs, int[] columnStarts, int neighbor) {
        for (int i = columnStarts[neighbor]; i < columnStarts[neighbor + 1]; i++) {
            var other = runs.get(i);
            // A brief opening into a crossing cave does not extend the shaft footprint.
            int overlap = Math.min(run.top, other.top) - Math.max(run.bottom, other.bottom);
            if (overlap >= MIN_SHAFT_HEIGHT) run.root().parent = other.root();
        }
    }

    private static void addExample(List<Integer> examples, int index) {
        if (examples.size() < MAX_EXAMPLES && !examples.contains(index)) examples.add(index);
    }

    private static String formatExamples(ChunkPos pos, List<Integer> examples) {
        var text = new StringBuilder();
        for (int index : examples) {
            int column = index / HEIGHT;
            if (!text.isEmpty()) text.append('|');
            text.append(pos.getBlockX(column % WIDTH)).append(';')
                    .append(MIN_Y + index % HEIGHT).append(';').append(pos.getBlockZ(column / WIDTH));
        }
        return text.toString();
    }

    private static final class Run {
        final int column, bottom, top;
        Run parent = this;
        Run longest;
        int lastColumn = -1, footprint;

        Run(int column, int bottom, int top) {
            this.column = column;
            this.bottom = bottom;
            this.top = top;
        }

        int height() {
            return top - bottom;
        }

        Run root() {
            Run run = this;
            while (run.parent != run) {
                run.parent = run.parent.parent;
                run = run.parent;
            }
            return run;
        }
    }
}
