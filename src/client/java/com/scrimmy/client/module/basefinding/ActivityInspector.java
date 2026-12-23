package com.scrimmy.client.module.basefinding;

import com.scrimmy.client.basefinding.ActivityFlags;
import com.scrimmy.client.basefinding.ActivityFlags.Kind;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.render.ActivityInspectorRenderer;
import com.scrimmy.client.setting.ModeSetting;
import com.scrimmy.client.setting.NumberSetting;
import com.scrimmy.client.setting.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientWorldEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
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
    private final ActivityFlags flags = new ActivityFlags();
    private ClientLevel world;
    private ActivityInspectorRenderer renderer;
    private List<Plate> plates = List.of();
    private int ticks;

    public record Plate(double x, double z, String label) {}

    public ActivityInspector() {
        super("ActivityInspector", "Highlight chunks with recent block changes below Y=0", Category.BASEFINDING);
        mode.tooltip("Eager shows any change. Balanced needs three touching changes. Careful needs three matching changes in a line.");
        plateY.tooltip("Set the fixed world height of the chunk plates.");
    }

    public ClientLevel world() { return world; }
    public List<Plate> plates() { return plates; }

    @Override public void initialize() {
        renderer = new ActivityInspectorRenderer(this);
        renderer.initialize();
        WorldRenderEvents.END_EXTRACTION.register(renderer::extract);
        WorldRenderEvents.END_MAIN.register(renderer::draw);
        ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((mc, level) -> reset(level));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> reset(null));
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> renderer.close());
        reset(Minecraft.getInstance().level);
    }

    public void changed(ClientLevel level, BlockPos pos, BlockState before, BlockState after) {
        if (!enabled() || pos.getY() >= 0 || before == after || level != Minecraft.getInstance().level) return;
        if (world != level) reset(level);
        flags.record(pos, classify(before, after), System.nanoTime());
    }

    private static Kind classify(BlockState before, BlockState after) {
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
        if (++ticks % REFRESH_TICKS == 0) refresh(mc);
    }

    @Override protected void onSettingChanged(Setting<?> setting) {
        if (renderer != null && enabled()) refresh(Minecraft.getInstance());
    }

    @Override protected void onDisable() { reset(null); }

    private void reset(ClientLevel level) {
        world = level;
        flags.clear();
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
