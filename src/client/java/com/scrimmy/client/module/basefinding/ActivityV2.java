package com.scrimmy.client.module.basefinding;

import com.scrimmy.client.finder.IdAgeTracker;
import com.scrimmy.client.island.IslandManager;
import com.scrimmy.client.island.IslandQueue;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.render.ActivityV2Renderer;
import com.scrimmy.client.setting.ColorSetting;
import com.scrimmy.client.setting.NumberSetting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;

import java.util.HashSet;
import java.util.Set;

/** Player finder based on the age of mob entity IDs. Passive: it only reads what the server sends. */
public final class ActivityV2 extends Module {
    public final NumberSetting minMobs, reach, keepMinutes;
    public final ColorSetting color;
    public final IdAgeTracker tracker = new IdAgeTracker();
    /** IDs a mob may trail the current number by before it counts as old. */
    private static final int MARGIN = 100;
    private final Set<Integer> announced = new HashSet<>();
    private ActivityV2Renderer renderer;
    private ClientLevel world;
    private boolean toldScrambled;

    public ActivityV2() {
        super("ActivityV2", "Guess where players are from old mob IDs", Category.BASEFINDING);
        minMobs = add(new NumberSetting("minMobs", "Old mobs needed", 3, 1, 20, 1));
        minMobs.tooltip("How many old mobs close together before a circle appears. Higher means fewer false alarms.");
        reach = add(new NumberSetting("reach", "Player reach (blocks)", 160, 64, 512, 16));
        reach.tooltip("How far a player keeps mobs loaded. Sets the size of the circle.");
        keepMinutes = add(new NumberSetting("keepMinutes", "Keep for (minutes)", 10, 1, 60, 1));
        keepMinutes.tooltip("How long a circle stays after its last old mob.");
        color = add(new ColorSetting("color", "Color", 0xff8f7bff));
        color.tooltip("Color of the circle and beam.");
    }

    public ClientLevel world() {
        return world;
    }

    @Override public void initialize() {
        renderer = new ActivityV2Renderer(this);
        renderer.initialize();
        WorldRenderEvents.END_EXTRACTION.register(renderer::extract);
        WorldRenderEvents.END_MAIN.register(renderer::draw);
        ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
            if (!enabled()) return;
            session(level);
            tracker.chunk(chunk.getPos().toLong(), System.currentTimeMillis());
        });
        ClientEntityEvents.ENTITY_LOAD.register(this::entity);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> renderer.close());
    }

    private void entity(Entity entity, ClientLevel level) {
        Minecraft client = Minecraft.getInstance();
        if (!enabled() || entity == client.player) return;
        session(level);
        var site = tracker.entity(entity.getId(), entity.getUUID(), entity instanceof Mob,
                entity.chunkPosition().toLong(), entity.getX(), entity.getY(), entity.getZ(),
                MARGIN, System.currentTimeMillis());
        if (site != null && site.count() >= minMobs.get() && announced.add(site.key)) {
            announce("Possible player", Math.round(site.x()) + ", " + Math.round(site.z()) + " within "
                    + Math.round(site.radius(reach.get())) + " blocks", IslandQueue.Type.WARNING);
        } else if (tracker.scrambled() && !toldScrambled) {
            toldScrambled = true;
            announce("ActivityV2 cannot work here", "Entity IDs are scrambled", IslandQueue.Type.INFO);
        }
    }

    private void announce(String title, String detail, IslandQueue.Type type) {
        if (IslandManager.enabled()) {
            IslandManager.post("ActivityV2:" + title + detail, "ActivityV2", type, title, detail, null,
                    IslandManager.WARNING_PRIORITY, 0, 0);
        } else if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.displayClientMessage(Component.literal(title + ": " + detail), false);
        }
    }

    private void session(ClientLevel next) {
        if (next == world) return;
        world = next;
        reset();
    }

    private void reset() {
        tracker.clear();
        announced.clear();
        toldScrambled = false;
        if (renderer != null) renderer.clear();
    }

    @Override public void onTick(Minecraft client) {
        session(client.level);
        long now = System.currentTimeMillis();
        tracker.tick(now);
        tracker.expire(now, (long) (keepMinutes.get() * 60_000));
    }

    @Override protected void onDisable() {
        world = null;
        reset();
    }
}
