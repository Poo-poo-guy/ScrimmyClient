package com.scrimmy.client.seedlab;

import com.mojang.logging.LogUtils;
import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.hud.MessageDetails;
import com.scrimmy.client.island.IslandManager;
import com.scrimmy.client.island.IslandQueue;
import com.scrimmy.client.mixin.PlatformOpenPathAccess;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.setting.ActionSetting;
import com.scrimmy.client.setting.SeedSetting;
import com.scrimmy.client.setting.Setting;
import com.scrimmy.client.util.LocalCsvFiles;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientWorldEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class SeedLab extends Module {
    public static final String OPEN_FOLDER_ACTION = "seedLabOpenFolder";
    private static final Logger LOG = LogUtils.getLogger();
    private static final String CHECK_NOTICE = "SeedLab:check";
    private static final String FOLDER_NOTICE = "SeedLab:folder";
    private static final String REPORT_FOLDER = "seed-lab";
    private static final int RADIUS = 3;
    private final SeedSetting seed = add(new SeedSetting());
    private final ActionSetting openFolder = add(new ActionSetting(OPEN_FOLDER_ACTION, "Open folder", this::openFolder));
    private final SeedLabScan.Worker worker = new SeedLabScan.Worker();
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1), task -> {
                Thread thread = new Thread(task, "Scrimmy SeedLab");
                thread.setDaemon(true);
                thread.setPriority(Thread.MIN_PRIORITY);
                return thread;
            });
    private final ArrayDeque<ChunkPos> remaining = new ArrayDeque<>();
    private ClientLevel scanWorld;
    private SeedLabScan scan;
    private Future<SeedLabScan.Report> report;
    private boolean snapshotsDone, openingFolder;

    public SeedLab() {
        super("SeedLab", "Compare nearby loaded Overworld chunks with vanilla terrain", Category.CLIENT);
        openFolder.tooltip("Open the folder containing SeedLab CSV reports.");
    }

    @Override public String keybindLabel() { return "Run check"; }

    @Override public void initialize() {
        ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((client, level) -> cancel());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> cancel());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            cancel();
            executor.shutdownNow();
        });
    }

    @Override public void onKeybindPressed(Minecraft client) {
        ClientLevel level = client.level;
        if (!enabled() || scan != null || client.player == null || level == null || !level.dimension().equals(Level.OVERWORLD))
            return;
        var seedValue = seed.seed();
        if (seedValue.isEmpty()) {
            notice(CHECK_NOTICE, "Set a seed first", "", IslandQueue.Type.WARNING, null);
            return;
        }
        if (level.getMinY() != SeedLabSample.MIN_Y || level.getMaxY() != SeedLabSample.MAX_Y) {
            notice(CHECK_NOTICE, "Overworld height differs from vanilla", "", IslandQueue.Type.WARNING, null);
            return;
        }

        var center = client.player.chunkPosition();
        var chunks = level.getChunkSource();
        for (int x = center.x - RADIUS; x <= center.x + RADIUS; x++) {
            for (int z = center.z - RADIUS; z <= center.z + RADIUS; z++) {
                if (chunks.getChunk(x, z, ChunkStatus.FULL, false) != null)
                    remaining.addLast(new ChunkPos(x, z));
            }
        }
        scanWorld = level;
        snapshotsDone = false;
        scan = new SeedLabScan(seedValue.getAsLong(), folder(client));
        var check = scan;
        var terrainWorker = worker;
        report = executor.submit(() -> terrainWorker.run(check));
    }

    @Override public void onTick(Minecraft client) {
        if (scan == null) return;
        if (client.level != scanWorld || client.player == null) {
            cancel();
            return;
        }
        if (report.isDone()) {
            try {
                finishReport(report.get());
            } catch (ExecutionException error) {
                LOG.warn("SeedLab check failed ({})", error.getCause().getClass().getSimpleName());
                notice(CHECK_NOTICE, "SeedLab check failed", "", IslandQueue.Type.WARNING, null);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } catch (CancellationException ignored) {
                // A cancelled check has no completion notice.
            }
            clearScan();
            return;
        }
        var ignoredSurface = scan.ignoredSurface;
        if (ignoredSurface == null || snapshotsDone || scan.samples.remainingCapacity() == 0) return;

        // Sample at most one loaded chunk per client tick; the worker receives only primitive data.
        var pos = remaining.pollFirst();
        if (pos == null) {
            snapshotsDone = scan.samples.offer(SeedLabScan.END);
        } else {
            var chunk = scanWorld.getChunkSource().getChunk(pos.x, pos.z, ChunkStatus.FULL, false);
            if (chunk != null) scan.samples.offer(SeedLabSample.actual(scanWorld, chunk, ignoredSurface));
        }
    }

    @Override protected void onDisable() { cancel(); }
    @Override protected void onSettingChanged(Setting<?> setting) { cancel(); }

    private void cancel() {
        if (scan != null) {
            scan.cancel();
            report.cancel(true);
            executor.purge();
            clearScan();
        }
        IslandManager.dismiss(CHECK_NOTICE, name());
    }

    private void finishReport(SeedLabScan.Report result) {
        if (result.file() == null) {
            openFolder.tooltip("Last check: could not write the CSV report.");
            notice(CHECK_NOTICE, "Could not write SeedLab CSV", "", IslandQueue.Type.WARNING, null);
            return;
        }
        String path = result.file().toString();
        openFolder.tooltip("Last report: " + path);
        notice(CHECK_NOTICE, "SeedLab CSV saved", result.summary(), IslandQueue.Type.SUCCESS,
                new MessageDetails(path, null));
    }

    private static Path folder(Minecraft client) {
        return LocalCsvFiles.directory(client.gameDirectory.toPath(), REPORT_FOLDER).toAbsolutePath().normalize();
    }

    private void openFolder() {
        if (openingFolder) return;
        Minecraft client = Minecraft.getInstance();
        openingFolder = true;
        try {
            Path directory = folder(client);
            CompletableFuture.supplyAsync(() -> launchFolder(directory), Util.nonCriticalIoPool())
                    .thenCompose(Process::onExit)
                    .whenComplete((process, error) -> client.execute(() -> {
                        openingFolder = false;
                        if (error != null) folderFailed(error.getCause() == null ? error : error.getCause());
                        else if (process.exitValue() != 0)
                            folderFailed(new IOException("Platform opener exited with status " + process.exitValue()));
                    }));
        } catch (RuntimeException error) {
            openingFolder = false;
            folderFailed(error);
        }
    }

    static Process launchFolder(Path directory) {
        try {
            LocalCsvFiles.createDirectory(directory);
            // Vanilla selects the platform opener. Its openPath wrapper swallows launch errors
            // and cannot report the exit status to the caller.
            var platform = (PlatformOpenPathAccess) (Object) Util.getPlatform();
            var process = new ProcessBuilder(platform.scrimmy$openUriArguments(directory.toUri()))
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            process.getOutputStream().close();
            return process;
        } catch (IOException error) {
            throw new CompletionException(error);
        }
    }

    private void folderFailed(Throwable error) {
        LOG.warn("SeedLab could not open the report folder", error);
        notice(FOLDER_NOTICE, "Could not open SeedLab folder", "", IslandQueue.Type.WARNING, null);
    }

    private void notice(String key, String title, String detail, IslandQueue.Type type, MessageDetails extras) {
        int priority = type == IslandQueue.Type.WARNING ? IslandManager.WARNING_PRIORITY : IslandManager.SUCCESS_PRIORITY;
        IslandManager.postVisual(key, name(), type, title, detail, priority, 5, ScrimmyClient.THEME.accent.get(), null, extras);
    }

    private void clearScan() {
        scanWorld = null;
        scan = null;
        report = null;
        remaining.clear();
    }
}
