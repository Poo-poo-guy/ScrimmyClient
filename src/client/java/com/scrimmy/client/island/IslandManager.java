package com.scrimmy.client.island;

import com.scrimmy.client.hud.MessageDetails;
import com.scrimmy.client.module.visual.Island;
import net.minecraft.client.Minecraft;

/** Public event API. No module-toggle listener is installed here. */
public final class IslandManager {
    public static final String DRILL_TRAIL = "DrillTrail", CHUNK_FINDER = "ChunkFinder";
    public static final String ACTIVITY_LOG = "ActivityLog", AUTO_TOTEM = "AutoTotem";
    public static final String PACKET_LAB = "PacketLab";
    public static final String LUCKY_ROLL = "LuckyRoll", FORTUNE = "Fortune";
    public static final int INFO_PRIORITY = 10, SUCCESS_PRIORITY = 20, WARNING_PRIORITY = 30, CRITICAL_PRIORITY = 40;
    private static volatile Island owner;
    private IslandManager() {}
    static Island module() { return owner; }
    public static void bind(Island module) { owner = module; }
    public static void registerSource(String source) {
        Island module = owner;
        if (module == null || source == null || source.isBlank()) return;
        Minecraft.getInstance().execute(() -> module.registerSource(source));
    }
    /** Client thread only. A negative token means muted or disabled. Recheck before delivering deferred work. */
    public static long deliveryToken(String source) {
        Island module = owner;
        return module == null || !module.accepting ? -1 : module.sourceToken(source);
    }
    public static boolean enabled() {
        Island module = owner;
        return module != null && module.enabled();
    }

    /** Client thread only. Visual messages suppress sound and may supply retained progress reels. */
    public static void postVisual(String key, String source, IslandQueue.Type type, String title, String detail,
                                  int priority, double duration, int tint, IslandReels reels) {
        postVisual(key, source, type, title, detail, priority, duration, tint, reels, null);
    }

    public static void postVisual(String key, String source, IslandQueue.Type type, String title, String detail,
                                  int priority, double duration, int tint, IslandReels reels, MessageDetails extras) {
        Island module = owner;
        if (module != null && module.accepting) {
            deliver(module, key, source, type, title, detail, null, priority, duration, 0, true, tint, reels, extras);
        }
    }

    /** Client thread only. Remove a source's own progress or result, even if it is waiting. */
    public static void dismiss(String key, String source) {
        Island module = owner;
        if (module != null && module.accepting) module.queue.dismiss(key, source, System.nanoTime() * 1e-9);
    }

    /** Null icon selects the type's vector icon. Nonpositive duration uses the Island default. */
    public static void post(String key, String source, IslandQueue.Type type, String title, String detail,
                            IslandQueue.Icon icon, int priority, double durationSeconds, float progress) {
        Island module = owner;
        if (module == null || !module.accepting || key == null || key.isBlank() || source == null || source.isBlank()
            || type == null || title == null) return;
        long epoch = module.epoch;
        Minecraft.getInstance().execute(() -> {
            if (!module.accepting || module.epoch != epoch) return;
            deliver(module, key, source, type, title, detail, icon, priority, durationSeconds, progress, false, 0, null, null);
        });
    }

    private static void deliver(Island module, String key, String source, IslandQueue.Type type, String title, String detail,
                                IslandQueue.Icon icon, int priority, double durationSeconds, float progress,
                                boolean silent, int tint, IslandReels reels, MessageDetails extras) {
        if (!module.registerSource(source).get()) return;
        double duration = Double.isFinite(durationSeconds) && durationSeconds > 0 ? durationSeconds : module.duration.get();
        module.queue.post(key, source, type, title, detail, icon, priority, Math.min(3600, duration),
                progress, System.nanoTime() * 1e-9, silent, tint, reels, extras);
        module.prepare();
    }
}
