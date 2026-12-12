package com.scrimmy.client.seedlab;

import net.minecraft.world.level.block.Block;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;

final class SeedLabScan {
    static final SeedLabSample END = new SeedLabSample(null, null, null);
    final ArrayBlockingQueue<SeedLabSample> samples = new ArrayBlockingQueue<>(2);
    volatile Set<Block> ignoredSurface;
    private final long seed;
    private final Path directory;
    private final long started = System.nanoTime();
    private boolean cancelled;

    SeedLabScan(long seed, Path directory) {
        this.seed = seed;
        this.directory = directory;
    }

    synchronized void cancel() {
        cancelled = true;
    }

    /** The executor owns this worker and its cache for the lifetime of the client. */
    static final class Worker {
        private SeedLabTerrain terrain;

        String run(SeedLabScan scan) throws InterruptedException, IOException {
            if (terrain == null) terrain = new SeedLabTerrain();
            terrain.useSeed(scan.seed);
            scan.ignoredSurface = terrain.ignoredSurface();
            StringBuilder csv = new StringBuilder("chunk_x,chunk_z,surface_match_percent,cavity_count,"
                    + "generation_ms,average_generation_ms,jvm_heap_used_mib\n");
            int chunks = 0, matched = 0, cavities = 0;
            long generationNanos = 0;
            for (var actual = scan.samples.take(); actual != END; actual = scan.samples.take()) {
                var result = terrain.expected(actual.pos());
                int chunkMatches = result.sample().surfaceMatches(actual);
                int chunkCavities = result.sample().cavities(actual);
                csv.append(String.format(Locale.ROOT, "%d,%d,%.2f,%d,%.3f,,%n",
                        actual.pos().x, actual.pos().z, percent(chunkMatches, 1),
                        chunkCavities, result.generationNanos() / 1e6));
                chunks++;
                matched += chunkMatches;
                cavities += chunkCavities;
                generationNanos += result.generationNanos();
            }

            var runtime = Runtime.getRuntime();
            double usedMiB = (runtime.totalMemory() - runtime.freeMemory()) / 1048576.0;
            String surface = chunks == 0 ? "" : String.format(Locale.ROOT, "%.2f", percent(matched, chunks));
            double average = chunks == 0 ? 0 : generationNanos / (chunks * 1e6);
            csv.append(String.format(Locale.ROOT, "summary,,%s,%d,,%.3f,%.1f%n", surface, cavities, average, usedMiB));
            scan.write(csv);
            return String.format(Locale.ROOT, "Surface %s  ·  %d cavities  ·  %.2f s",
                    surface.isEmpty() ? "n/a" : surface + "%", cavities, (System.nanoTime() - scan.started) / 1e9);
        }

        private static double percent(int matches, int chunks) {
            return matches * 100.0 / (chunks * SeedLabSample.COLUMNS);
        }
    }

    private void write(CharSequence csv) throws IOException {
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "seed-lab-" + System.currentTimeMillis() + "-", ".tmp");
        try {
            Files.writeString(temporary, csv);
            String filename = temporary.getFileName().toString();
            Path target = directory.resolve(filename.substring(0, filename.length() - 4) + ".csv");
            synchronized (this) {
                if (cancelled || Thread.currentThread().isInterrupted()) throw new CancellationException();
                try {
                    Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(temporary, target);
                }
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
