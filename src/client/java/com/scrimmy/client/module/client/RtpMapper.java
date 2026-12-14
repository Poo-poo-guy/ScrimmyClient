package com.scrimmy.client.module.client;

import com.google.gson.JsonObject;
import com.scrimmy.client.config.SettingCodec;
import com.scrimmy.client.gui.RtpMapScreen;
import com.scrimmy.client.gui.RtpSettingsScreen;
import com.scrimmy.client.island.IslandManager;
import com.scrimmy.client.island.IslandQueue;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.rtp.RtpMapData;
import com.scrimmy.client.rtp.RtpMapData.Landing;
import com.scrimmy.client.setting.ActionSetting;
import com.scrimmy.client.setting.BooleanSetting;
import com.scrimmy.client.setting.KeybindSetting;
import com.scrimmy.client.setting.ModeSetting;
import com.scrimmy.client.setting.NumberSetting;
import com.scrimmy.client.setting.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientWorldEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class RtpMapper extends Module {
    private static final long SECOND = 1_000_000_000L;
    private static final Pattern COOLDOWN = Pattern.compile("\\b(?:cooldowns?|wait(?:ing|ed|s)?|seconds?)\\b", Pattern.CASE_INSENSITIVE);
    private static final String NUMBER = "(\\d+(?:\\.\\d+)?)";
    private static final Pattern DURATION = Pattern.compile(
            NUMBER + "\\s*(seconds?|secs?|s|minutes?|mins?|m)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern ANY_NUMBER = Pattern.compile(NUMBER);

    private enum Phase { READY, AWAITING_JUMP, SETTLING, BETWEEN_LANDINGS, RETRY }

    private final BooleanSetting running, stopOnScreen;
    private final KeybindSetting mapKey;
    private final NumberSetting maxLandings, settle, delay, timeout, retry, jumpDistance, halfExtent;
    private final ModeSetting dotColor;
    private final List<NumberSetting> advancedNumbers;

    private RtpMapData data;
    private ClientLevel world;
    private LocalPlayer player;
    private Screen startScreen;
    private Phase phase;
    private boolean restoring;
    private long deadline, landingTime, newestRecordedAt;
    private int runLandings;
    private double lastX, lastY, lastZ, landingX, landingZ;

    public RtpMapper() {
        super("RtpMapper", "Run /rtp and plot Overworld landings on a region map", Category.CLIENT);
        running = add(new BooleanSetting("running", "Run Auto RTP", false));
        add(new ActionSetting("openMap", "Open map", () -> openMap(Minecraft.getInstance())))
                .tooltip("View recorded landings on the overworld region grid.");
        mapKey = add(new KeybindSetting("mapKey", "Open map key"));
        maxLandings = add(new NumberSetting("maxLandings", "Max landings", 0, 0, 1000, 1));
        stopOnScreen = add(new BooleanSetting("stopOnScreen", "Stop on open screen", true));
        dotColor = new ModeSetting("dotColor", "Dot color", "Theme accent", "Theme accent", "White", "By age");
        halfExtent = new NumberSetting("halfExtent", "Map half extent (blocks)", 225000, 5000, 1000000, 1);
        settle = seconds("settle", "Settle time (s)", 3, 0);
        delay = seconds("delay", "Landing delay (s)", 2, 0);
        timeout = seconds("timeout", "Teleport timeout (s)", 10, 1);
        retry = seconds("retry", "Retry delay (s)", 10, 0);
        jumpDistance = new NumberSetting("jumpDistance", "Jump distance (blocks)", 500, 1, 10000, 1);
        advancedNumbers = List.of(settle, delay, timeout, retry, jumpDistance, halfExtent);
        advancedNumbers.forEach(setting -> setting.onChange(this::changed));
        dotColor.onChange(this::changed);
        add(new ActionSetting("advancedSettings", "RTP settings", () -> {
            Minecraft client = Minecraft.getInstance();
            client.setScreen(new RtpSettingsScreen(advancedNumbers, dotColor, client.screen));
        })).tooltip("Change teleport timing, jump distance, map extent and dot color.");
        running.tooltip("Start or stop sending /rtp. Only Overworld landings are saved.");
        mapKey.tooltip("Open the region map while playing.");
        maxLandings.tooltip("Stop after this many landings in the current run. Zero is unlimited.");
        stopOnScreen.tooltip("Stop when a screen opens. Starting from settings waits until you close the settings.");
    }

    private NumberSetting seconds(String key, String label, int initial, int min) {
        return new NumberSetting(key, label, initial, min, 60, .5);
    }

    @Override public void initialize() {
        data = new RtpMapData(FabricLoader.getInstance().getConfigDir().resolve("scrimmyclient/rtp-map.json"));
        data.load();
        IslandManager.registerSource(name());
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> onSystemMessage(message));
        ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((client, level) -> {
            if (level != world) stop("World changed");
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> stop("Disconnected"));
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            stop("");
            data.save();
        });
    }

    @Override public String keybindLabel() { return "Start/Stop"; }
    @Override public void onKeybindPressed(Minecraft client) { running.toggle(); }
    @Override public void beginRestore() {
        restoring = true;
        advancedNumbers.forEach(Setting::reset);
        dotColor.reset();
    }

    @Override public JsonObject extraConfig() {
        JsonObject values = new JsonObject();
        advancedNumbers.forEach(setting -> SettingCodec.write(values, setting));
        SettingCodec.write(values, dotColor);
        return values;
    }

    @Override public void extraConfig(JsonObject values) {
        advancedNumbers.forEach(setting -> SettingCodec.read(values, setting));
        SettingCodec.read(values, dotColor);
    }

    @Override public void endRestore() {
        running.set(phase != null);
        restoring = false;
    }
    @Override protected void onDisable() { stop(""); }

    @Override protected void onSettingChanged(Setting<?> setting) {
        if (setting != running || restoring) return;
        if (running.get()) start(Minecraft.getInstance());
        else stop("");
    }

    public int mapKey() { return mapKey.get(); }
    public int halfExtent() { return halfExtent.get().intValue(); }
    public String dotColor() { return dotColor.get(); }
    public RtpMapData data() { return data; }
    public long newestRecordedAt() { return newestRecordedAt; }

    public void openMap(Minecraft client) {
        if (data != null) client.setScreen(new RtpMapScreen(this, client.screen));
    }

    private void start(Minecraft client) {
        ClientPacketListener connection = client.getConnection();
        if (client.level == null || client.player == null || connection == null || !connection.getConnection().isConnected()) {
            running.set(false);
            return;
        }
        enabled(true);
        world = client.level;
        player = client.player;
        startScreen = stopOnScreen.get() ? client.screen : null;
        phase = Phase.READY;
        runLandings = 0;
    }

    private void stop(String detail) {
        if (phase == null) return;
        boolean started = phase != Phase.READY;
        phase = null;
        world = null;
        player = null;
        startScreen = null;
        running.set(false);
        data.save();
        if (started) notice("RtpMapper:stop", "RtpMapper stopped", detail, IslandQueue.Type.INFO);
    }

    @Override public void onTick(Minecraft client) {
        if (phase == null) return;
        ClientPacketListener connection = client.getConnection();
        if (client.level != world || client.player != player || connection == null || !connection.getConnection().isConnected()) {
            stop("World changed");
            return;
        }
        if (stopOnScreen.get() && client.screen != null) {
            if (phase != Phase.READY || client.screen != startScreen) stop("Screen opened");
            return;
        }
        if (client.isPaused()) return;
        long now = System.nanoTime();
        switch (phase) {
            case READY -> {
                startScreen = null;
                sendRtp(connection, now);
                notice("RtpMapper:start", "RtpMapper started", "", IslandQueue.Type.INFO);
            }
            case AWAITING_JUMP, RETRY -> checkForLanding(connection, now);
            case SETTLING -> {
                if (now - deadline >= 0) recordLanding();
            }
            case BETWEEN_LANDINGS -> {
                if (now - deadline >= 0) sendRtp(connection, now);
            }
        }
    }

    private void sendRtp(ClientPacketListener connection, long now) {
        lastX = player.getX();
        lastY = player.getY();
        lastZ = player.getZ();
        phase = Phase.AWAITING_JUMP;
        deadline = now + nanos(timeout.get());
        connection.sendCommand("rtp");
    }

    private void checkForLanding(ClientPacketListener connection, long now) {
        double x = player.getX(), y = player.getY(), z = player.getZ();
        double dx = x - lastX, dy = y - lastY, dz = z - lastZ;
        lastX = x;
        lastY = y;
        lastZ = z;
        double threshold = jumpDistance.get();
        if (dx * dx + dy * dy + dz * dz > threshold * threshold) {
            landingX = x;
            landingZ = z;
            landingTime = System.currentTimeMillis();
            phase = Phase.SETTLING;
            deadline = now + nanos(settle.get());
        } else if (now - deadline >= 0) {
            if (phase == Phase.RETRY) sendRtp(connection, now);
            else {
                phase = Phase.RETRY;
                deadline = now + nanos(retry.get());
            }
        }
    }

    private void recordLanding() {
        if (world.dimension().equals(Level.OVERWORLD)) {
            int region = RtpMapData.region(landingX, landingZ, halfExtent());
            data.add(new Landing(landingX, landingZ, landingTime, region));
            newestRecordedAt = System.nanoTime();
            runLandings++;
            int number = data.landings().size();
            notice("RtpMapper:landing", "Landing #" + number + ", Region " + region, "", IslandQueue.Type.SUCCESS);
            if (maxLandings.get() > 0 && runLandings >= maxLandings.get()) {
                stop("Landing limit reached");
                return;
            }
        }
        phase = Phase.BETWEEN_LANDINGS;
        deadline = System.nanoTime() + nanos(delay.get());
    }

    private void onSystemMessage(Component message) {
        if (phase != Phase.AWAITING_JUMP && phase != Phase.RETRY) return;
        String text = message.getString();
        if (!COOLDOWN.matcher(text).find()) return;
        phase = Phase.RETRY;
        deadline = System.nanoTime() + nanos(cooldownSeconds(text, retry.get()));
    }

    static double cooldownSeconds(String message, double fallback) {
        Matcher duration = DURATION.matcher(message);
        double seconds = 0;
        boolean matched = false;
        while (duration.find()) {
            matched = true;
            char unit = duration.group(2).charAt(0);
            seconds += Double.parseDouble(duration.group(1)) * (unit == 'm' || unit == 'M' ? 60 : 1);
        }
        if (matched) return seconds;
        Matcher number = ANY_NUMBER.matcher(message);
        return number.find() ? Double.parseDouble(number.group(1)) : fallback;
    }

    private static long nanos(double seconds) {
        // Bound server-supplied values so monotonic deadline arithmetic can wrap safely.
        return (long) Math.min(seconds * SECOND, Long.MAX_VALUE / 2.0);
    }

    private void notice(String key, String title, String detail, IslandQueue.Type type) {
        int priority = type == IslandQueue.Type.SUCCESS ? IslandManager.SUCCESS_PRIORITY : IslandManager.INFO_PRIORITY;
        IslandManager.postVisual(key, name(), type, title, detail, priority, 2.5, 0, null);
    }
}
