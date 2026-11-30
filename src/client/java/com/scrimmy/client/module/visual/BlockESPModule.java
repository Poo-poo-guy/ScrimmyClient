package com.scrimmy.client.module.visual;

import com.scrimmy.client.esp.BlockEspCache;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.render.BlockEspRenderer;
import com.scrimmy.client.setting.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientWorldEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import java.util.IdentityHashMap;
import java.util.Map;

public final class BlockESPModule extends Module {
    private static final String[] GROUPS = {"Storage", "Ores", "Ancient Debris", "Spawners", "Portals", "Beds", "Respawn Anchors"};
    private static final int[] DEFAULTS = {0xff55b88a, 0xff82bea0, 0xffbc8e76, 0xffbb859f, 0xff9586c4, 0xff7bb7ab, 0xffa18ac4};
    public final MultiSelectSetting groups;
    public final BlockListSetting custom, blockColors;
    public final ColorSetting fillColor, outlineColor, tracerColor;
    public final NumberSetting range, maxBlocks;
    public final BooleanSetting throughWalls, tracers;
    public final ModeSetting mode, tracerOrigin, tracerColorMode;
    public static final int MAX_BLOCKS = 512;
    public static final double SCAN_SPEED = 1;
    public static final double THICKNESS = 1.5;
    public static final double FILL_OPACITY = .12;
    public static final double HIDDEN_OPACITY = .32;
    public static final double FADE_TIME = .3;
    public static final double DISTANCE_FADE = .65;
    public static final double PULSE_STRENGTH = .12;
    public static final double PULSE_SPEED = .5;
    public static final boolean DIM_OCCLUDED = true;
    public static final boolean PULSE = false;
    public static final double TRACER_OPACITY = .45;
    public static final int MAX_TRACERS = 32;
    public static final double TRACER_WIDTH = 1;
    public final BlockEspCache cache = new BlockEspCache(this);
    private final BlockEspRenderer renderer = new BlockEspRenderer(this);
    private final Map<Block, Integer> colors = new IdentityHashMap<>();
    private boolean settingsDirty = true;

    public BlockESPModule() {
        super("BlockESP", "Cached, smoothly fading block highlights and tracers", Category.RENDER);
        groups = add(new MultiSelectSetting("blockGroups", "Blocks",
                java.util.List.of("Storage", "Ancient Debris", "Spawners"), true, GROUPS));
        custom = add(new BlockListSetting("customBlocks", "Extra blocks", BlockESPModule::validBlock));
        range = n("range", "Range", 96, 16, 256, 8);
        maxBlocks = n("maxBlocks", "Max drawn blocks", MAX_BLOCKS, 64, BlockEspCache.MAX_RENDERED, 64);
        mode = m("mode", "Style", "Outline + Fill", "Outline", "Fill", "Outline + Fill");
        throughWalls = b("throughWalls", "Through walls", true);
        tracers = b("tracersEnabled", "Tracers", false);
        tracerOrigin = m("tracerOrigin", "Tracer origin", "Crosshair", "Crosshair", "Feet");
        fillColor = add(new ColorSetting("fillColor", "Fill color", 0x1e55b88a));
        outlineColor = add(new ColorSetting("outlineColor", "Outline color", DEFAULTS[0]));
        tracerColor = add(new ColorSetting("tracerColor", "Tracer color", 0x7255b88a));
        tracerColorMode = m("tracerColorMode", "Tracer color mode", "Custom", "Custom", "Same as block");
        BlockListSetting overrides = new BlockListSetting("blockColors", "Block colors", BlockESPModule::validBlock);
        // Preserve the old non-storage palette as ordinary removable per-type overrides.
        Map<String, Integer> defaults = new java.util.LinkedHashMap<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            Identifier id = BuiltInRegistries.BLOCK.getKey(block);
            int group = id.getNamespace().equals("minecraft") ? groupOf(id.getPath()) : -1;
            if (group > 0) defaults.put(id.toString(), DEFAULTS[group]);
        }
        overrides.set(defaults);
        blockColors = add(overrides);
        fillColor.tooltip("Default fill tint and opacity (A); type colors can override the tint.");
        outlineColor.tooltip("Default outline tint and opacity (A); type colors can override the tint.");
        tracerColor.tooltip("Tracer tint and opacity (A) in Custom mode.");
        tracerColorMode.tooltip("Use the tracer color or the block's resolved outline color, including opacity.");
        blockColors.tooltip("Optional type tints; remove an entry to use the default fill and outline colors. A multiplies their opacity. Does not select blocks.");
        groups.tooltip("Choose the kinds of blocks to highlight.");
        custom.tooltip("Add individual blocks with a color override; these colors take priority over Block colors.");
        range.tooltip("Draw highlights within this many blocks of you; loaded blocks stay remembered.");
        maxBlocks.tooltip("Limit drawn highlights to keep rendering fast.");
        mode.tooltip("Draw outlines, filled boxes, or both.");
        throughWalls.tooltip("Dim world highlights behind solid blocks.");
        tracers.tooltip("Draw a line toward nearby highlighted blocks.");
        tracerOrigin.tooltip("Start steady tracers at the crosshair or your interpolated feet.");
    }
    private static boolean validBlock(String id) {
        Identifier key = Identifier.tryParse(id);
        return key != null && BuiltInRegistries.BLOCK.containsKey(key) && !BuiltInRegistries.BLOCK.getValue(key).defaultBlockState().isAir();
    }
    private NumberSetting n(String key, String label, double value, double min, double max, double step) { return add(new NumberSetting(key, label, value, min, max, step)); }
    private BooleanSetting b(String key, String label, boolean value) { return add(new BooleanSetting(key, label, value)); }
    private ModeSetting m(String key, String label, String value, String... options) { return add(new ModeSetting(key, label, value, options)); }
    @Override protected void onSettingChanged(Setting<?> setting) {
        if (setting == groups || setting == custom || setting == blockColors) settingsDirty = true;
        if (setting == mode || setting == tracers || setting == custom || setting == blockColors
            || setting == fillColor || setting == outlineColor || setting == tracerColor || setting == tracerColorMode)
            renderer.invalidate();
    }
    private static int groupOf(String path) {
        if (path.equals("chest") || path.equals("trapped_chest") || path.equals("barrel") || path.equals("ender_chest") || path.equals("shulker_box") || path.endsWith("_shulker_box")) return 0;
        if (path.endsWith("_ore")) return 1;
        if (path.equals("ancient_debris")) return 2;
        if (path.equals("spawner") || path.equals("trial_spawner")) return 3;
        if (path.equals("nether_portal") || path.equals("end_portal") || path.equals("end_portal_frame")) return 4;
        if (path.endsWith("_bed")) return 5;
        return path.equals("respawn_anchor") ? 6 : -1;
    }
    private void refreshSettings() {
        Map<Block, Integer> next = new IdentityHashMap<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            Identifier id = BuiltInRegistries.BLOCK.getKey(block);
            int group = id.getNamespace().equals("minecraft") ? groupOf(id.getPath()) : -1;
            String key = id.toString();
            if ((group < 0 || !groups.get().contains(GROUPS[group])) && !custom.get().containsKey(key)) continue;
            Integer color = custom.get().getOrDefault(key, blockColors.get().get(key));
            next.put(block, color);
        }
        boolean changed = !next.keySet().equals(colors.keySet());
        boolean recolored = !next.equals(colors);
        colors.clear(); colors.putAll(next);
        if (changed) cache.rebuild();
        if (recolored) renderer.invalidate();
        settingsDirty = false;
    }
    public boolean matches(Block block) { return colors.containsKey(block); }
    private int blockColor(Block block, int base) {
        Integer tint = colors.get(block);
        return tint == null ? base : ((tint >>> 24) * (base >>> 24) / 255 << 24) | (tint & 0xffffff);
    }
    public int fillColor(Block block) { return blockColor(block, fillColor.get()); }
    public int outlineColor(Block block) { return blockColor(block, outlineColor.get()); }
    public int tracerColor(Block block) {
        return tracerColorMode.get().equals("Same as block") ? outlineColor(block) : tracerColor.get();
    }
    @Override public void initialize() {
        WorldRenderEvents.END_EXTRACTION.register(renderer::extract);
        WorldRenderEvents.END_MAIN.register(renderer::draw);
        ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> { if (enabled() && chunk != null) cache.load(level, chunk); });
        ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> { if (enabled()) cache.unload(level, chunk); });
        ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((client, level) -> clear());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> clear());
    }
    @Override protected void onEnable() { settingsDirty = true; }
    @Override protected void onDisable() { clear(); }
    private void clear() { cache.clear(); renderer.close(); }
    @Override public void onTick(Minecraft client) {
        if (settingsDirty) refreshSettings();
        cache.tick(client);
    }
}
