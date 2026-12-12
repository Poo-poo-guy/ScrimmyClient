package com.scrimmy.client.seedlab;

import com.mojang.logging.LogUtils;
import com.scrimmy.client.util.LocalCsvFiles;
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
    private final long startedMillis = System.currentTimeMillis();
    private boolean cancelled;

    SeedLabScan(long seed, Path directory) {
        this.seed = seed;
        this.directory = directory;
    }

    synchronized void cancel() {
        cancelled = true;
    }

    record Report(String summary, Path file) {}

    /** The executor owns this worker and its cache for the lifetime of the client. */
    static final class Worker {
        private SeedLabTerrain terrain;

        Report run(SeedLabScan scan) throws InterruptedException {
            if (terrain == null) terrain = new SeedLabTerrain();
            terrain.useSeed(scan.seed);
            scan.ignoredSurface = terrain.ignoredSurface();
            StringBuilder csv = new StringBuilder("chunk_x,chunk_z,surface_match_percent,cavity_count,"
                    + "generation_ms,average_generation_ms,jvm_heap_used_mib,"
                    + "cavity_min_y,cavity_max_y,shaft_count,shaft_max_height,examples\n");
            int chunks = 0, matched = 0, cavities = 0;
            int shaftChunks = 0, shafts = 0, shaftMaxHeightTotal = 0;
            int cavityMinYTotal = 0, cavityMaxYTotal = 0;
            long generationNanos = 0;
            for (var actual = scan.samples.take(); actual != END; actual = scan.samples.take()) {
                var result = terrain.expected(actual.pos());
                int chunkMatches = result.sample().surfaceMatches(actual);
                var findings = SeedLabFindings.compare(result.sample(), actual);
                csv.append(String.format(Locale.ROOT, "%d,%d,%.2f,%d,%.3f,,,%s,%s,%d,%d,%s%n",
                        actual.pos().x, actual.pos().z, percent(chunkMatches, 1),
                        findings.cavities(), result.generationNanos() / 1e6,
                        cavityY(findings.cavities(), findings.cavityMinY()), cavityY(findings.cavities(), findings.cavityMaxY()),
                        findings.shafts(), findings.shaftMaxHeight(), findings.examples()));
                chunks++;
                matched += chunkMatches;
                cavities += findings.cavities();
                cavityMinYTotal += findings.cavityMinY();
                cavityMaxYTotal += findings.cavityMaxY();
                if (findings.shafts() > 0) shaftChunks++;
                shafts += findings.shafts();
                shaftMaxHeightTotal += findings.shaftMaxHeight();
                generationNanos += result.generationNanos();
            }

            var runtime = Runtime.getRuntime();
            double usedMiB = (runtime.totalMemory() - runtime.freeMemory()) / 1048576.0;
            String surface = chunks == 0 ? "" : String.format(Locale.ROOT, "%.2f", percent(matched, chunks));
            double average = chunks == 0 ? 0 : generationNanos / (chunks * 1e6);
            csv.append(String.format(Locale.ROOT, "summary,,%s,%d,,%.3f,%.1f,%s,%s,%d,%d,%n",
                    surface, cavities, average, usedMiB, cavityY(cavities, cavityMinYTotal),
                    cavityY(cavities, cavityMaxYTotal), shafts, shaftMaxHeightTotal));
            Path file = null;
            try {
                file = scan.write(csv);
            } catch (CancellationException cancelled) {
                throw cancelled;
            } catch (IOException | RuntimeException error) {
                LogUtils.getLogger().warn("SeedLab could not write its CSV report", error);
            }
            String summary = String.format(Locale.ROOT, "Surface %s  ·  %d cavities  ·  Shaft chunks %d  ·  %.2f s",
                    surface.isEmpty() ? "n/a" : surface + "%", cavities, shaftChunks, (System.nanoTime() - scan.started) / 1e9);
            return new Report(summary, file);
        }

        private static String cavityY(int cavities, int y) {
            return cavities == 0 ? "" : Integer.toString(y);
        }

        private static double percent(int matches, int chunks) {
            return matches * 100.0 / (chunks * SeedLabSample.COLUMNS);
        }
    }

    private Path write(CharSequence csv) throws IOException {
        LocalCsvFiles.createDirectory(directory);
        Path target = LocalCsvFiles.filename(directory, "seed-lab", startedMillis);
        Path temporary = Files.createTempFile(directory, "seed-lab-", ".tmp");
        try {
            Files.writeString(temporary, csv);
            synchronized (this) {
                if (cancelled || Thread.currentThread().isInterrupted()) throw new CancellationException();
                try {
                    Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(temporary, target);
                }
            }
            return target;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
