package com.scrimmy.client.module.basefinding;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.cave.CaveAnalysis;
import com.scrimmy.client.cave.CaveScanner;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.render.CaveMarkers;
import com.scrimmy.client.setting.BooleanSetting;
import com.scrimmy.client.setting.ColorSetting;
import com.scrimmy.client.setting.NumberSetting;
import com.scrimmy.client.setting.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientWorldEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class CaveAnalyzer extends Module {
    public static final int MARKER_LIMIT = 8;
    private static final int ANALYSIS_INTERVAL = 8;
    public final NumberSetting scanRange = add(new NumberSetting("scanRange", "Scan Range (Chunks)", 3, 1, 6, 1));
    public final NumberSetting passageSize = add(new NumberSetting("passageSize", "Minimum Passage Size", 5, 3, 9, 1));
    public final NumberSetting caveLength = add(new NumberSetting("caveLength", "Minimum Cave Length", 40, 16, 192, 1));
    public final NumberSetting maxMarkers = add(new NumberSetting("maxMarkers", "Max Markers Shown", 3, 1, MARKER_LIMIT, 1));
    public final ColorSetting markerColor = add(new ColorSetting("markerColor", "Marker Color", 0xff70d6db));
    public final BooleanSetting showDistance = add(new BooleanSetting("showDistance", "Show Distance", true));

    private final CaveScanner scanner = new CaveScanner();
    private final CaveMarkers markers = new CaveMarkers(this);
    private final ExecutorService worker = Executors.newSingleThreadExecutor(action -> {
        Thread thread = new Thread(action, "Scrimmy CaveAnalyzer");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });
    private ClientLevel world;
    private CaveAnalysis analysis;
    private CaveScanner.Area area;
    private Future<List<CaveAnalysis.Candidate>> task;
    private CaveAnalysis.Request submitted;
    private boolean refresh = true;
    private int cooldown;

    public CaveAnalyzer() {
        super("CaveAnalyzer", "Find loaded caves with room to glide using an elytra", Category.BASEFINDING);
        scanRange.tooltip("Horizontal scan radius in chunks. Includes only terrain already loaded by the client.");
        passageSize.tooltip("Minimum width and height in blocks for the clear glide route.");
        caveLength.tooltip("Minimum connected glide route length in blocks.");
        maxMarkers.tooltip("Maximum number of cave markers visible at once.");
        markerColor.tooltip("The default color follows the client accent. Change it to override the accent.");
        showDistance.tooltip("Show the distance to each marker in blocks.");
    }

    @Override public void initialize() {
        markers.initialize();
        ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
            if (enabled() && chunk != null) scanner.load(level, chunk);
        });
        ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> { if (enabled()) scanner.unload(level, chunk); });
        ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((mc, level) -> session(level));
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
            session(null);
            worker.shutdownNow();
        });
        session(Minecraft.getInstance().level);
    }

    public ClientLevel world() { return world; }

    public int color() {
        int color = markerColor.get();
        return color == markerColor.defaultValue() ? ScrimmyClient.THEME.accent.get() : color;
    }

    public void changed(ClientLevel level, LevelChunk chunk) {
        if (enabled()) scanner.changed(level, chunk);
    }

    private void session(ClientLevel level) {
        if (world == level) return;
        world = level;
        resetAnalysis();
        markers.clear();
    }

    @Override protected void onEnable() { resetAnalysis(); }

    @Override protected void onDisable() {
        resetAnalysis();
        markers.retire();
    }

    private void resetAnalysis() {
        cancel();
        scanner.reset(enabled() ? world : null);
        analysis = enabled() && world != null ? new CaveAnalysis() : null;
        area = null;
        cooldown = 0;
        refresh = true;
    }

    private void cancel() {
        if (task != null) task.cancel(true);
        task = null;
        submitted = null;
    }

    @Override protected void onSettingChanged(Setting<?> setting) {
        if (setting == scanRange || setting == passageSize || setting == caveLength || setting == maxMarkers) {
            cancel();
            refresh = true;
        }
    }

    @Override public void onTick(Minecraft mc) {
        if (mc.level != world) session(mc.level);
        if (world == null || mc.player == null || mc.isPaused()) return;
        if (analysis == null) resetAnalysis();
        scanner.tick(mc.player.getBlockX() >> 4, mc.player.getBlockZ() >> 4, scanRange.get().intValue());
        if (task != null && task.isDone()) {
            try {
                markers.select(task.get(), submitted.anchors());
            } catch (ExecutionException error) {
                LoggerFactory.getLogger("ScrimmyClient").error("Cave analysis failed", error.getCause());
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            task = null;
        }
        markers.tick(mc, task == null);
        if (cooldown > 0) cooldown--;
        if (cooldown != 0 || task != null) return;
        double x = mc.player.getX(), y = mc.player.getEyeY(), z = mc.player.getZ();
        boolean terrainChanged = scanner.hasChanges();
        if (!refresh && !terrainChanged && submitted != null &&
                squared(x - submitted.x(), y - submitted.y(), z - submitted.z()) < 16) return;
        if (area == null || terrainChanged) area = scanner.area();
        var request = new CaveAnalysis.Request(area, passageSize.get().intValue(), caveLength.get().intValue(),
                maxMarkers.get().intValue(), x, y, z, markers.anchors(), markers.anchorMask());
        var current = analysis;
        task = worker.submit(() -> current.analyze(request));
        submitted = request;
        refresh = false;
        cooldown = ANALYSIS_INTERVAL;
    }

    private static double squared(double x, double y, double z) { return x * x + y * y + z * z; }
}
