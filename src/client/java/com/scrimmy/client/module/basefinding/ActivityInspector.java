package com.scrimmy.client.module.basefinding;

import com.scrimmy.client.basefinding.ActivityFlags;
import com.scrimmy.client.basefinding.ActivityFlags.Kind;
import com.scrimmy.client.basefinding.NaturalUpdateContext;
import com.scrimmy.client.basefinding.NaturalUpdateFilter;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.render.ActivityInspectorRenderer;
import com.scrimmy.client.setting.BooleanSetting;
import com.scrimmy.client.setting.ModeSetting;
import com.scrimmy.client.setting.NumberSetting;
import com.scrimmy.client.setting.Setting;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientWorldEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.Comparator;
import java.util.List;

public final class ActivityInspector extends Module {
    private static final int REFRESH_TICKS = 4;
    public final ModeSetting mode = add(new ModeSetting("mode", "Mode", "Balanced", "Eager", "Balanced", "Careful"));
    public final NumberSetting plateY = add(new NumberSetting("plateY", "Plate Y", 64, -64, 320, 1));
    public final BooleanSetting ignoreNatural = add(new BooleanSetting("ignoreNatural", "Ignore natural updates", true));
    private final ActivityFlags flags = new ActivityFlags();
    private final NaturalUpdateContext context = new NaturalUpdateContext();
    private final LongArrayFIFOQueue filtered = new LongArrayFIFOQueue();
    private String debugLabel = "ActivityInspector | Filtered (10s): 0";
    private int debugCount;
    private ClientLevel world;
    private ActivityInspectorRenderer renderer;
    private List<Plate> plates = List.of();
    private int ticks;

    public record Plate(double x, double z, String label) {}

    public ActivityInspector() {
        super("ActivityInspector", "Highlight chunks with recent block changes below Y=0", Category.BASEFINDING);
        mode.tooltip("Eager shows any change. Balanced needs three touching changes. Careful needs three matching changes in a line.");
        plateY.tooltip("Set the fixed world height of the chunk plates.");
        ignoreNatural.tooltip("Skip natural block changes. The F3 overlay shows how many were skipped in the last 10 seconds.");
    }

    public ClientLevel world() { return world; }
    public List<Plate> plates() { return plates; }

    @Override public void initialize() {
        renderer = new ActivityInspectorRenderer(this);
        renderer.initialize();
        WorldRenderEvents.END_EXTRACTION.register(renderer::extract);
        WorldRenderEvents.END_MAIN.register(renderer::draw);
        ClientEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof FallingBlockEntity block && level == Minecraft.getInstance().level)
                context.loaded(block, enabled() && ignoreNatural.get());
        });
        ClientEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof FallingBlockEntity block && level == Minecraft.getInstance().level)
                context.unloaded(block, enabled() && ignoreNatural.get());
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("scrimmyclient", "activity_inspector_debug"), (g, delta) -> {
            Minecraft mc = Minecraft.getInstance();
            if (enabled() && mc.level == world && world != null && !mc.options.hideGui && mc.getDebugOverlay().showDebugScreen())
                g.drawString(mc.font, debugLabel, 4, g.guiHeight() - mc.font.lineHeight - 4, 0xffeeeeee);
        });
        ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((mc, level) -> reset(level));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> reset(null));
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> renderer.close());
        reset(Minecraft.getInstance().level);
    }

    public void changed(ClientLevel level, BlockPos pos, BlockState before, BlockState after) {
        if (!enabled() || pos.getY() >= 0 || before == after || level != Minecraft.getInstance().level) return;
        if (world != level) reset(level);
        long now = System.nanoTime();
        if (ignoreNatural.get()) {
            if (before.is(BlockTags.SAPLINGS) && after.is(BlockTags.LOGS)) context.treeRoot(pos, after);
            if (NaturalUpdateFilter.ignores(before, after, pos, level)) {
                filtered.enqueue(now);
                return;
            }
            if (NaturalUpdateContext.needsContext(before, after)) {
                context.record(pos, before, after);
                return;
            }
        }
        flags.record(pos, classify(before, after), now);
    }

    public static Kind classify(BlockState before, BlockState after) {
        if (redstone(before) || redstone(after)) return Kind.REDSTONE;
        if (before.getBlock() instanceof LiquidBlock || after.getBlock() instanceof LiquidBlock
                || before.getFluidState() != after.getFluidState()) return Kind.FLUID;
        if (after.isAir()) return Kind.REMOVED;
        if (before.isAir()) return Kind.PLACED;
        return Kind.OTHER;
    }

    private static boolean redstone(BlockState state) {
        return state.isSignalSource() || state.hasProperty(BlockStateProperties.POWERED)
                || state.getBlock() instanceof PistonBaseBlock
                || state.is(Blocks.PISTON_HEAD) || state.is(Blocks.MOVING_PISTON)
                || state.is(Blocks.REDSTONE_WIRE) || state.is(Blocks.REDSTONE_LAMP);
    }

    @Override public void onTick(Minecraft mc) {
        if (mc.level != world) reset(mc.level);
        long now = System.nanoTime();
        int contextual = context.flush(change -> flags.record(change.pos(), classify(change.before(), change.after()), now));
        for (int i = 0; i < contextual; i++) filtered.enqueue(now);
        while (!filtered.isEmpty() && now - filtered.firstLong() >= ActivityFlags.WINDOW_NANOS) filtered.dequeueLong();
        if (filtered.size() != debugCount) {
            debugCount = filtered.size();
            debugLabel = "ActivityInspector | Filtered (10s): " + debugCount;
        }
        if (++ticks % REFRESH_TICKS == 0) refresh(mc);
    }

    @Override protected void onSettingChanged(Setting<?> setting) {
        if (setting == ignoreNatural) {
            flags.clear();
            plates = List.of();
            context.clearPending();
        }
        if (renderer != null && enabled()) refresh(Minecraft.getInstance());
    }

    @Override protected void onDisable() { reset(world); }

    private void reset(ClientLevel level) {
        if (world != level) context.clear();
        else context.clearPending();
        world = level;
        flags.clear();
        filtered.clear();
        debugCount = 0;
        debugLabel = "ActivityInspector | Filtered (10s): 0";
        plates = List.of();
        ticks = 0;
        if (renderer != null) renderer.clear();
    }

    private void refresh(Minecraft mc) {
        if (world == null || world != mc.level || mc.player == null) return;
        ActivityFlags.Mode sensitivity = switch (mode.get()) {
            case "Eager" -> ActivityFlags.Mode.EAGER;
            case "Careful" -> ActivityFlags.Mode.CAREFUL;
            default -> ActivityFlags.Mode.BALANCED;
        };
        int px = mc.player.chunkPosition().x;
        int pz = mc.player.chunkPosition().z;
        plates = flags.summarize(sensitivity, System.nanoTime()).stream()
                .filter(s -> world.hasChunk(s.chunkX(), s.chunkZ()))
                .sorted(Comparator.comparingLong(s -> {
                    long dx = (long) s.chunkX() - px, dz = (long) s.chunkZ() - pz;
                    return dx * dx + dz * dz;
                }))
                .limit(ActivityInspectorRenderer.MAX_PLATES)
                .map(s -> {
                    String label = s.label();
                    return new Plate(s.chunkX() * 16.0, s.chunkZ() * 16.0, label);
                })
                .toList();
    }
}
