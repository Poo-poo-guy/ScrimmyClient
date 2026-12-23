package com.scrimmy.client.module.visual;

import com.scrimmy.client.gui.HudEditorScreen;
import com.scrimmy.client.island.IslandManager;
import com.scrimmy.client.island.IslandQueue;
import com.scrimmy.client.island.IslandReels;
import com.scrimmy.client.luckyroll.LuckyRollGuide;
import com.scrimmy.client.luckyroll.LuckyRollTarget;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.notification.NotificationCenter;
import com.scrimmy.client.setting.BooleanSetting;
import com.scrimmy.client.setting.KeybindSetting;
import com.scrimmy.client.setting.NumberSetting;
import com.scrimmy.client.setting.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;
import java.util.Random;

public final class LuckyRoll extends Module {
    private static final String SOURCE = IslandManager.LUCKY_ROLL;
    private static final String ROLL = "LuckyRoll:roll", ARRIVAL = "LuckyRoll:arrival";
    private static final double ARRIVAL_TIME = 3;
    private static final LuckyRollTarget.Rarity[] RARITIES = {
            LuckyRollTarget.Rarity.COMMON, LuckyRollTarget.Rarity.RARE, LuckyRollTarget.Rarity.LEGENDARY
    };
    private final KeybindSetting rollKey = add(new KeybindSetting("rollKey", "Roll key"));
    private final KeybindSetting clearKey = add(new KeybindSetting("clearKey", "Clear key"));
    private final NumberSetting minimum = add(new NumberSetting("minimumDistance", "Minimum distance", 2000, 100, 225_000, 100));
    private final NumberSetting maximum = add(new NumberSetting("maximumDistance", "Maximum distance", 20_000, 100, 225_000, 100));
    private final BooleanSetting rarity = add(new BooleanSetting("rarity", "Rarity", true));
    private final BooleanSetting showGuide = add(new BooleanSetting("showGuide", "Show guide", true));
    private final NumberSetting arrival = add(new NumberSetting("arrivalDistance", "Arrival distance", 32, 1, 100, 1));
    private final NumberSetting resultTime = add(new NumberSetting("resultTime", "Result display time (s)", 5, 1, 20, .5));
    private final Press rollPress = new Press(), clearPress = new Press();
    private final LuckyRollGuide guide = new LuckyRollGuide();
    private final Random random = new Random();
    private ResourceKey<Level> dimension;
    private LuckyRollTarget target;
    private double rollEnd;

    public LuckyRoll() {
        super(SOURCE, "Roll a random destination and follow a guide to it", Category.VISUAL);
        rollKey.tooltip("Roll a new destination. Esc clears the binding.");
        clearKey.tooltip("Cancel a roll or clear the current destination. Esc clears the binding.");
        minimum.tooltip("Lower distance bound in blocks. The two bounds are sorted when rolling.");
        maximum.tooltip("Upper distance bound in blocks. The border can reduce the reachable range.");
        rarity.tooltip("Common rolls are shorter, Rare rolls go farther, and Legendary rolls go farthest.");
        showGuide.tooltip("Show a movable arrow and remaining distance after rolling.");
        resultTime.tooltip("How long the destination coordinates stay on screen.");
        arrival.tooltip("Horizontal distance from the target that counts as arriving.");
    }

    public int rollKey() { return rollKey.get(); }
    public boolean hasTarget() { return target != null; }

    @Override public void initialize() {
        guide.initialize();
        ClientTickEvents.START_CLIENT_TICK.register(this::handleKeys);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("scrimmyclient", "lucky_roll"), (g, delta) -> {
            if (enabled() && !(Minecraft.getInstance().screen instanceof HudEditorScreen)) renderGuide(g);
        });
    }

    @Override protected void onDisable() {
        clear();
        rollPress.key = clearPress.key = -1;
    }

    @Override protected void onSettingChanged(Setting<?> setting) {
        if (setting == showGuide && !showGuide.get()) guide.clear();
    }

    private void handleKeys(Minecraft client) {
        if (!enabled()) return;
        // Sample before vanilla opens a screen for a key such as Advancements.
        long window = client.getWindow().handle();
        boolean roll = rollPress.sample(window, rollKey.get());
        boolean clear = clearPress.sample(window, clearKey.get());
        if (client.screen == null && client.getOverlay() == null && client.player != null && client.level != null) {
            if (clear) clear();
            else if (roll) start(client);
        }
    }

    @Override public void onTick(Minecraft client) {
        if (target == null) return;
        if (rollEnd != 0) {
            if (now() < rollEnd && IslandManager.deliveryToken(SOURCE) >= 0) return;
            rollEnd = 0;
            showResult();
        }
        if (!inTargetDimension(client)) return;
        double distance = target.distanceFrom(client.player.getX(), client.player.getZ());
        if (distance <= arrival.get()) {
            message(ARRIVAL, IslandQueue.Type.SUCCESS, "You made it", SOURCE, ARRIVAL_TIME, target.rarity().color);
            target = null;
            guide.clear();
        } else if (showGuide.get()) {
            guide.prepare(client, distance);
        }
    }

    public void renderGuide(GuiGraphics g) {
        if (!enabled() || target == null || rollEnd != 0 || !showGuide.get()) return;
        Minecraft client = Minecraft.getInstance();
        if (inTargetDimension(client)) guide.render(g, client, target);
    }

    private boolean inTargetDimension(Minecraft client) {
        return client.player != null && client.level != null && dimension.equals(client.level.dimension());
    }

    private void start(Minecraft client) {
        clear();
        dimension = client.level.dimension();
        var border = client.level.getWorldBorder();
        target = LuckyRollTarget.pick(random, client.player.getX(), client.player.getZ(), minimum.get(), maximum.get(),
                border.getMinX(), border.getMinZ(), border.getMaxX(), border.getMaxZ(), rarity.get());
        if (target == null) {
            message(ROLL, IslandQueue.Type.WARNING, "No destination in range", "LuckyRoll · Try a different distance range", resultTime.get(), 0);
            return;
        }
        if (IslandManager.deliveryToken(SOURCE) < 0) {
            showResult();
            return;
        }
        double start = now();
        double extra = target.rarity().extraTime;
        double directionStop = 1.02 + extra * .45, distanceStop = 1.42 + extra * .60, rarityStop = 1.68 + extra;
        boolean useRarity = target.rarity() != LuckyRollTarget.Rarity.PLAIN;
        double duration = (useRarity ? rarityStop : distanceStop) + .23;
        rollEnd = start + duration;
        IslandReels.Reel directions = new IslandReels.Reel(directionEntries(), directionStop);
        IslandReels.Reel distances = new IslandReels.Reel(distanceEntries(), distanceStop);
        IslandReels reels = useRarity
                ? new IslandReels(start, duration, directions, distances, new IslandReels.Reel(rarityEntries(), rarityStop))
                : new IslandReels(start, duration, directions, distances);
        IslandManager.postVisual(ROLL, SOURCE, IslandQueue.Type.PROGRESS, "Rolling a destination", "",
                IslandManager.SUCCESS_PRIORITY, duration + .25, 0, reels);
    }

    private void showResult() {
        String title = target.direction() + " · " + blocks(target.distance());
        String coordinates = String.format(Locale.ROOT, "X %.1f · Z %.1f", target.x(), target.z());
        String detail = target.rarity() == LuckyRollTarget.Rarity.PLAIN ? coordinates : target.rarity().label + " · " + coordinates;
        message(ROLL, IslandQueue.Type.SUCCESS, title, detail, resultTime.get(), target.rarity().color);
    }

    private void clear() {
        if (dimension == null) return;
        dimension = null;
        target = null;
        rollEnd = 0;
        guide.clear();
        IslandManager.dismiss(ROLL, SOURCE);
        IslandManager.dismiss(ARRIVAL, SOURCE);
        NotificationCenter.dismiss(ROLL);
        NotificationCenter.dismiss(ARRIVAL);
    }

    private static void message(String key, IslandQueue.Type type, String title, String detail, double duration, int tint) {
        if (IslandManager.enabled()) {
            int priority = type == IslandQueue.Type.WARNING ? IslandManager.WARNING_PRIORITY : IslandManager.SUCCESS_PRIORITY;
            IslandManager.postVisual(key, SOURCE, type, title, detail, priority, duration, tint, null);
        } else {
            NotificationCenter.message(key, title, detail, duration, tint);
        }
    }

    private String[] directionEntries() {
        String[] entries = new String[12];
        double sector = Math.PI / 4;
        int start = random.nextInt(8);
        for (int i = 0; i < entries.length - 1; i++) entries[i] = LuckyRollTarget.direction((start + i) * sector);
        entries[entries.length - 1] = target.direction();
        return entries;
    }

    private String[] distanceEntries() {
        String[] entries = new String[16];
        double low = Math.min(minimum.get(), maximum.get()), high = Math.max(minimum.get(), maximum.get());
        for (int i = 0; i < entries.length - 1; i++) entries[i] = blocks(low + random.nextDouble() * (high - low));
        entries[entries.length - 1] = blocks(target.distance());
        return entries;
    }

    private String[] rarityEntries() {
        String[] entries = new String[18];
        int last = entries.length - 1;
        int offset = target.rarity().ordinal() - 1;
        for (int i = 0; i <= last; i++) entries[i] = RARITIES[Math.floorMod(offset + i - last, RARITIES.length)].label;
        return entries;
    }

    private static String blocks(double distance) { return Math.round(distance) + " blocks"; }
    private static double now() { return System.nanoTime() * 1e-9; }

    private static final class Press {
        private int key = -1;
        private boolean down;

        boolean sample(long window, int binding) {
            boolean held = binding >= 0 && GLFW.glfwGetKey(window, binding) == GLFW.GLFW_PRESS;
            boolean pressed = key == binding && held && !down;
            key = binding;
            down = held;
            return pressed;
        }
    }
}
