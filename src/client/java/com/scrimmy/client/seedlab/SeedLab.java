package com.scrimmy.client.seedlab;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.notification.NotificationCenter;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.setting.SeedSetting;
import com.scrimmy.client.setting.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientWorldEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class SeedLab extends Module {
    private static final int RADIUS = 3;
    private final SeedSetting seed = add(new SeedSetting());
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
    private Future<String> report;
    private boolean snapshotsDone;

    public SeedLab() {
        super("SeedLab", "Compare nearby loaded Overworld chunks with vanilla terrain", Category.CLIENT);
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
            showNotice("Set a seed first");
            return;
        }
        if (level.getMinY() != SeedLabSample.MIN_Y || level.getMaxY() != SeedLabSample.MAX_Y) {
            showNotice("Overworld height differs from vanilla");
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
        scan = new SeedLabScan(seedValue.getAsLong(), FabricLoader.getInstance().getGameDir().resolve("scrimmyclient/seed-lab"));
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
                showNotice(report.get());
            } catch (ExecutionException error) {
                LoggerFactory.getLogger("ScrimmyClient").warn("SeedLab check failed ({})", error.getCause().getClass().getSimpleName());
                showNotice("SeedLab check failed");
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
        NotificationCenter.dismiss(this);
    }

    private void showNotice(String message) {
        NotificationCenter.message(this, name(), message, 5, ScrimmyClient.THEME.accent.get());
    }

    private void clearScan() {
        scanWorld = null;
        scan = null;
        report = null;
        remaining.clear();
    }
}
