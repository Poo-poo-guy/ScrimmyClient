package com.scrimmy.client.module.client;

import com.scrimmy.client.island.IslandManager;
import com.scrimmy.client.island.IslandQueue;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.packetlab.PacketLabBlockCountLog;
import com.scrimmy.client.packetlab.PacketLabChunkSizeLog;
import com.scrimmy.client.packetlab.PacketLabPaletteLog;
import com.scrimmy.client.packetlab.PacketLabSession;
import com.scrimmy.client.packetlab.PacketLabSession.Stop;
import com.scrimmy.client.packetlab.SideChannelScanner;
import com.scrimmy.client.setting.ActionSetting;
import com.scrimmy.client.setting.BooleanSetting;
import com.scrimmy.client.setting.KeybindSetting;
import com.scrimmy.client.setting.NumberSetting;
import com.scrimmy.client.setting.Setting;
import com.scrimmy.client.util.LocalCsvFiles;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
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
    private static PacketLabPaletteLog activePaletteLog;
    private static final String PALETTE_STATUS = "PacketLab:paletteLog";
    private static PacketLabBlockCountLog activeBlockCountLog;
    private static final String BLOCK_COUNT_STATUS = "PacketLab:blockCountLog";
    private final BooleanSetting recording;
    private final NumberSetting farDistance;
    private final NumberSetting maxSize;
    private final BooleanSetting outgoing;
    private final KeybindSetting recordKey;
    private final KeybindSetting markerKey;
    private final BooleanSetting chunkSizeLogging;
    private final PacketLabChunkSizeLog chunkSizeLog = new PacketLabChunkSizeLog();
    private final ActionSetting clearChunkSizeLog;
    private final BooleanSetting paletteLogging;
    private final PacketLabPaletteLog paletteLog = new PacketLabPaletteLog();
    private final ActionSetting clearPaletteLog;
    private final BooleanSetting blockCountLogging;
    private final PacketLabBlockCountLog blockCountLog = new PacketLabBlockCountLog();
    private final ActionSetting clearBlockCountLog;

    private final BooleanSetting sideChannelScanning;
    private final BooleanSetting sideChannelRaw;
    private PacketLabSession session;
    private Connection scanConnection;
    private SideChannelScanner scanner;
    private boolean restoring, syncing, recordDown, markerDown;

    public PacketLab() {
        super("PacketLab", "Record packet metadata to a local CSV", Category.CLIENT);
        group("recordingSection", "Packet recording", false).tooltip("The main packet log, saved to CSV while recording.");
        recording = add(new BooleanSetting("recording", "Recording", false));
        recording.tooltip("Start or stop a local recording while connected to a world.");
        recordKey = add(new KeybindSetting("recordKey", "Record key"));
        recordKey.tooltip("Toggle recording while playing.");
        markerKey = add(new KeybindSetting("markerKey", "Marker key"));
        markerKey.tooltip("Insert a numbered marker into the current recording.");
        farDistance = add(new NumberSetting("farDistance", "Far distance (blocks)", 160, 1, 4096, 1));
        farDistance.tooltip("Distances above this threshold are flagged. Applies to the next recording.");
        maxSize = add(new NumberSetting("maxLogSize", "Max log size (MB)", 50, 1, 500, 1));
        maxSize.tooltip("Maximum CSV size in decimal megabytes. Applies to the next recording.");
        outgoing = add(new BooleanSetting("outgoing", "Log outgoing packets", false));
        outgoing.tooltip("Also record the type and size of packets your client sends. Contents are never stored. Applies to the next recording.");

        group("chunkSizeSection", "Chunk size test", false).tooltip("Tests whether chunk packet size gives bases away.");
        chunkSizeLogging = add(new BooleanSetting("chunkSizeLog", "Log chunk sizes", false));
        chunkSizeLogging.tooltip("Record decoded chunk section bytes, block entities, and non-empty sections.");
        add(new ActionSetting("exportChunkSizeLog", "Export to CSV", this::exportChunkSizeLog))
                .tooltip("Save the current rows in the PacketLab folder in the client run directory.");
        clearChunkSizeLog = add(new ActionSetting("clearChunkSizeLog", "Clear", chunkSizeLog::clear));
        clearChunkSizeLog.tooltip("Clear the recorded chunk size rows from memory.");

        group("paletteSection", "Palette test", false).tooltip("Tests for blocks a chunk lists but does not use.");
        paletteLogging = add(new BooleanSetting("paletteLog", "Log palettes", false));
        paletteLogging.tooltip("Record which blocks each received chunk section lists and which it uses.");
        add(new ActionSetting("exportPaletteLog", "Export to CSV", this::exportPaletteLog))
                .tooltip("Save the current palette rows in the PacketLab folder.");
        clearPaletteLog = add(new ActionSetting("clearPaletteLog", "Clear", paletteLog::clear));
        clearPaletteLog.tooltip("Clear the recorded palette rows from memory.");

        group("blockCountSection", "Block count test", false).tooltip("Tests for blocks the server hides but still counts.");
        blockCountLogging = add(new BooleanSetting("blockCountLog", "Log mismatches", false));
        blockCountLogging.tooltip("Compare the block count the server sends for each chunk section with the blocks it sends.");
        add(new ActionSetting("exportBlockCountLog", "Export to CSV", this::exportBlockCountLog))
                .tooltip("Save the mismatched sections in the PacketLab folder.");
        clearBlockCountLog = add(new ActionSetting("clearBlockCountLog", "Clear", blockCountLog::clear));
        clearBlockCountLog.tooltip("Clear the block count results from memory.");

        group("sideChannelSection", "Side-channel scanner", false).tooltip("Looks for packet numbers that may leak information.");
        sideChannelScanning = add(new BooleanSetting("sideChannelScanner", "Scan packets", false));
        sideChannelScanning.tooltip("Analyze incoming play packets locally while PacketLab is enabled.");
        sideChannelRaw = add(new BooleanSetting("sideChannelRawCsv", "Write raw CSV", false));
        sideChannelRaw.tooltip("Append observed values to raw.csv while the scanner is active.");

        group("filesSection", "Files", false).tooltip("Open the log folder or delete old recordings.");
        add(new ActionSetting("openFolder", "Open log folder", this::openFolder))
                .tooltip("Open the folder containing local PacketLab CSV files.");
        add(new ActionSetting("clearLogs", "Delete old recordings", this::clearLogs))
                .tooltip("Delete completed packet recordings. Test exports are kept.");
    }

    @Override public void initialize() {
        ClientPlayConnectionEvents.INIT.register((handler, client) -> {
            scanConnection = handler.getConnection();
            updateScanner();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            if (scanConnection == handler.getConnection()) {
                scanConnection = null;
                updateScanner();
            }
            stop(Stop.DISCONNECT);
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            PacketLabSession current = session;
            stop(Stop.SHUTDOWN);
            scanConnection = null;
            updateScanner();
            if (current != null) current.awaitWriter();
            if (scanner != null) scanner.await();
        });
    }

    @Override public void beginRestore() {
        restoring = true;
    }

    @Override public void endRestore() {
        syncRecording(session != null && session.recording());
        restoring = false;
        updateChunkSizeLogging();
        updatePaletteLogging();
        updateBlockCountLogging();
        updateScanner();
    }

    @Override protected void onEnable() {
        updateChunkSizeLogging();
        updatePaletteLogging();
        updateBlockCountLogging();
        updateScanner();
    }

    @Override protected void onDisable() {
        updateChunkSizeLogging();
        updatePaletteLogging();
        updateBlockCountLogging();
        updateScanner();
        stop(Stop.USER);
        recordDown = markerDown = false;
    }

    @Override protected void onSettingChanged(Setting<?> setting) {
        if (setting == chunkSizeLogging && !restoring) updateChunkSizeLogging();
        if (setting == paletteLogging && !restoring) updatePaletteLogging();
        if (setting == blockCountLogging && !restoring) updateBlockCountLogging();
        if ((setting == sideChannelScanning || setting == sideChannelRaw) && !restoring) updateScanner();
        if (setting != recording || restoring || syncing) return;
        if (recording.get()) start(Minecraft.getInstance());
        else stop(Stop.USER);
    }

    @Override public void onTick(Minecraft client) {
        if (sideChannelScanning.get() && scanConnection != null
                && (scanner == null || !scanner.scanning(scanConnection))) updateScanner();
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
        if (scanner != null && scanner.scanning(scanConnection)) scanner.report();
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

    private void updateScanner() {
        if (restoring) return;
        boolean wanted = enabled() && sideChannelScanning.get() && scanConnection != null;
        if (scanner != null) {
            if (wanted && scanner.scanning(scanConnection)) {
                scanner.writeRaw(sideChannelRaw.get());
                return;
            }
            scanner.stop();
            if (!scanner.finished()) return;
            scanner = null;
        }
        if (wanted) {
            scanner = new SideChannelScanner(scanConnection, folder(Minecraft.getInstance()).resolve("sidechannels"),
                    sideChannelRaw.get());
        }
    }

    private void updateChunkSizeLogging() {
        activeChunkSizeLog = enabled() && chunkSizeLogging.get() ? chunkSizeLog : null;
    }

    public static void recordChunkSize(ClientboundLevelChunkWithLightPacket packet) {
        if (activeChunkSizeLog == null) return;
        var level = Minecraft.getInstance().level;
        if (level != null) activeChunkSizeLog.record(level, packet);
    }

    private void updatePaletteLogging() {
        activePaletteLog = enabled() && paletteLogging.get() ? paletteLog : null;
    }

    public static void recordPalette(ClientboundLevelChunkWithLightPacket packet) {
        if (activePaletteLog == null) return;
        var level = Minecraft.getInstance().level;
        if (level != null) activePaletteLog.record(level, packet.getX(), packet.getZ());
    }

    private void updateBlockCountLogging() {
        activeBlockCountLog = enabled() && blockCountLogging.get() ? blockCountLog : null;
    }

    public static void recordBlockCount(ClientboundLevelChunkWithLightPacket packet) {
        if (activeBlockCountLog == null) return;
        var level = Minecraft.getInstance().level;
        if (level != null) activeBlockCountLog.record(level, packet.getX(), packet.getZ());
    }

    public String actionLabel(ActionSetting setting) {
        if (setting == clearBlockCountLog) {
            return "Clear (" + blockCountLog.size() + " bad / " + blockCountLog.chunks() + " chunks)";
        }
        if (setting == clearPaletteLog) {
            return "Clear (" + paletteLog.size() + (paletteLog.full() ? " rows, full)" : " rows)");
        }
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

    private void exportPaletteLog() {
        try {
            Path file = paletteLog.export(folder(Minecraft.getInstance()));
            notice(PALETTE_STATUS, "Palette log exported", file.getFileName().toString(), false);
        } catch (IOException | RuntimeException error) {
            notice(PALETTE_STATUS, "Palette export failed", "Could not write the CSV file", true);
        }
    }

    private void exportBlockCountLog() {
        try {
            Path file = blockCountLog.export(folder(Minecraft.getInstance()));
            notice(BLOCK_COUNT_STATUS, "Block count log exported", file.getFileName().toString(), false);
        } catch (IOException | RuntimeException error) {
            notice(BLOCK_COUNT_STATUS, "Block count export failed", "Could not write the CSV file", true);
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
