package com.scrimmy.client.module.client;

import com.scrimmy.client.island.IslandManager;
import com.scrimmy.client.island.IslandQueue;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.packetlab.PacketLabChunkSizeLog;
import com.scrimmy.client.packetlab.PacketLabSession;
import com.scrimmy.client.packetlab.PacketLabSession.Stop;
import com.scrimmy.client.setting.ActionSetting;
import com.scrimmy.client.setting.BooleanSetting;
import com.scrimmy.client.setting.KeybindSetting;
import com.scrimmy.client.setting.NumberSetting;
import com.scrimmy.client.setting.Setting;
import com.scrimmy.client.util.LocalCsvFiles;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

public final class PacketLab extends Module {
    private static final String SOURCE = IslandManager.PACKET_LAB;
    private static final String STATUS = "PacketLab:recording";
    private static final String CHUNK_SIZE_STATUS = "PacketLab:chunkSizeLog";
    // The chunk handler and module controls both run on the client thread.
    private static PacketLabChunkSizeLog activeChunkSizeLog;
    private final BooleanSetting recording = add(new BooleanSetting("recording", "Recording", false));
    private final NumberSetting farDistance = add(new NumberSetting("farDistance", "Far distance (blocks)", 160, 1, 4096, 1));
    private final NumberSetting maxSize = add(new NumberSetting("maxLogSize", "Max log size (MB)", 50, 1, 500, 1));
    private final BooleanSetting outgoing = add(new BooleanSetting("outgoing", "Log outgoing packets", false));
    private final KeybindSetting recordKey = add(new KeybindSetting("recordKey", "Record key"));
    private final KeybindSetting markerKey = add(new KeybindSetting("markerKey", "Marker key"));
    private final BooleanSetting chunkSizeLogging = add(new BooleanSetting("chunkSizeLog", "Chunk size log", false));
    private final PacketLabChunkSizeLog chunkSizeLog = new PacketLabChunkSizeLog();
    private final ActionSetting clearChunkSizeLog;

    private PacketLabSession session;
    private boolean restoring, syncing, recordDown, markerDown;

    public PacketLab() {
        super("PacketLab", "Record packet metadata to a local CSV", Category.CLIENT);
        recording.tooltip("Start or stop a local recording while connected to a world.");
        farDistance.tooltip("Distances above this threshold are flagged. Applies to the next recording.");
        maxSize.tooltip("Maximum CSV size in decimal megabytes. Applies to the next recording.");
        outgoing.tooltip("Also record the type and size of packets your client sends. Contents are never stored. Applies to the next recording.");
        recordKey.tooltip("Toggle recording while playing.");
        markerKey.tooltip("Insert a numbered marker into the current recording.");
        add(new ActionSetting("openFolder", "Open log folder", this::openFolder))
                .tooltip("Open the folder containing local PacketLab CSV files.");
        add(new ActionSetting("clearLogs", "Clear logs", this::clearLogs))
                .tooltip("Delete completed PacketLab recordings.");
        chunkSizeLogging.tooltip("Record decoded chunk section bytes, block entities, and non-empty sections.");
        add(new ActionSetting("exportChunkSizeLog", "Export chunk size log", this::exportChunkSizeLog))
                .tooltip("Save the current rows in the PacketLab folder in the client run directory.");
        clearChunkSizeLog = add(new ActionSetting("clearChunkSizeLog", "Clear", chunkSizeLog::clear));
        clearChunkSizeLog.tooltip("Clear the recorded chunk size rows from memory.");
    }

    @Override public void initialize() {
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> stop(Stop.DISCONNECT));
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            PacketLabSession current = session;
            stop(Stop.SHUTDOWN);
            if (current != null) current.awaitWriter();
        });
    }

    @Override public void beginRestore() {
        restoring = true;
    }

    @Override public void endRestore() {
        syncRecording(session != null && session.recording());
        restoring = false;
        updateChunkSizeLogging();
    }

    @Override protected void onEnable() {
        updateChunkSizeLogging();
    }

    @Override protected void onDisable() {
        updateChunkSizeLogging();
        stop(Stop.USER);
        recordDown = markerDown = false;
    }

    @Override protected void onSettingChanged(Setting<?> setting) {
        if (setting == chunkSizeLogging && !restoring) updateChunkSizeLogging();
        if (setting != recording || restoring || syncing) return;
        if (recording.get()) start(Minecraft.getInstance());
        else stop(Stop.USER);
    }

    @Override public void onTick(Minecraft client) {
        if (session != null) {
            session.tick();
            if (!session.recording()) syncRecording(false);
        }

        boolean recordHeld = down(client, recordKey.get());
        boolean markerHeld = down(client, markerKey.get());
        if (client.screen == null) {
            if (recordHeld && !recordDown) recording.toggle();
            if (markerHeld && !markerDown && session != null) session.marker();
        }
        recordDown = recordHeld;
        markerDown = markerHeld;
    }

    private void start(Minecraft client) {
        var connection = client.getConnection();
        if (!enabled() || client.player == null || client.level == null || connection == null
                || !connection.getConnection().isConnected() || session != null) {
            syncRecording(false);
            String detail = !enabled() ? "Enable the module first"
                    : session != null ? "The previous recording is finishing" : "Join a world first";
            notice("PacketLab is idle", detail, true);
            return;
        }
        session = PacketLabSession.start(client, connection.getConnection(), folder(client), farDistance.get(),
                maxSize.get().longValue() * 1_000_000L, outgoing.get(), this::finished);
        notice("PacketLab started", "Recording to disk", false);
    }

    private void stop(Stop reason) {
        if (session != null) session.finish(reason);
        syncRecording(false);
    }

    private void finished(PacketLabSession completed, Stop reason) {
        if (session != completed) return;
        completed.finish(reason);
        session = null;
        syncRecording(false);
        notice("PacketLab stopped", reason == Stop.USER ? "Log saved" : reason.detail, reason.warning);
    }

    private void syncRecording(boolean value) {
        syncing = true;
        recording.set(value);
        syncing = false;
    }

    private static boolean down(Minecraft client, int binding) {
        return binding >= 0 && GLFW.glfwGetKey(client.getWindow().handle(), binding) == GLFW.GLFW_PRESS;
    }

    private static void notice(String title, String detail, boolean warning) {
        notice(STATUS, title, detail, warning);
    }

    private static void notice(String status, String title, String detail, boolean warning) {
        IslandManager.postVisual(status, SOURCE, warning ? IslandQueue.Type.WARNING : IslandQueue.Type.INFO,
                title, detail, warning ? IslandManager.WARNING_PRIORITY : IslandManager.INFO_PRIORITY, 4, 0, null);
    }

    private void updateChunkSizeLogging() {
        activeChunkSizeLog = enabled() && chunkSizeLogging.get() ? chunkSizeLog : null;
    }

    public static void recordChunkSize(ClientboundLevelChunkWithLightPacket packet) {
        if (activeChunkSizeLog == null) return;
        var level = Minecraft.getInstance().level;
        if (level != null) activeChunkSizeLog.record(level, packet);
    }

    public String actionLabel(ActionSetting setting) {
        return setting == clearChunkSizeLog ? "Clear (" + chunkSizeLog.size() + " rows)" : setting.label();
    }

    private void exportChunkSizeLog() {
        try {
            Path file = chunkSizeLog.export(folder(Minecraft.getInstance()));
            notice(CHUNK_SIZE_STATUS, "Chunk size log exported", file.getFileName().toString(), false);
        } catch (IOException | RuntimeException error) {
            notice(CHUNK_SIZE_STATUS, "Chunk size export failed", "Could not write the CSV file", true);
        }
    }

    private static Path folder(Minecraft client) {
        return LocalCsvFiles.directory(client.gameDirectory.toPath(), "packet-lab");
    }

    private void openFolder() {
        try {
            var path = folder(Minecraft.getInstance());
            LocalCsvFiles.createDirectory(path);
            Util.getPlatform().openPath(path.toAbsolutePath());
        } catch (IOException | RuntimeException error) {
            notice("PacketLab folder unavailable", "Could not open the log folder", true);
        }
    }

    private void clearLogs() {
        var path = folder(Minecraft.getInstance());
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return;
        Path current = session == null ? null : session.file();
        try (var files = Files.newDirectoryStream(path, "packet-lab-*.csv")) {
            for (Path file : files) {
                if (!file.equals(current) && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) Files.deleteIfExists(file);
            }
            notice("PacketLab logs cleared", "", false);
        } catch (IOException | RuntimeException error) {
            notice("PacketLab could not clear logs", "Some recordings may remain", true);
        }
    }
}
