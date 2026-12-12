package com.scrimmy.client.module;

import com.google.gson.JsonObject;
import com.scrimmy.client.config.SettingCodec;
import com.scrimmy.client.module.visual.BlockESPModule;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BlockEspColorsTest {
    @BeforeAll static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    private static void refresh(BlockESPModule module) throws Exception {
        var method = BlockESPModule.class.getDeclaredMethod("refreshSettings");
        method.setAccessible(true); method.invoke(module);
    }
    @Test void defaultsPreserveBlockPaletteAndIndependentAlpha() throws Exception {
        BlockESPModule module = new BlockESPModule(); refresh(module);
        assertEquals(0x1e55b88a, module.fillColor(Blocks.CHEST));
        assertEquals(0xff55b88a, module.outlineColor(Blocks.CHEST));
        assertEquals(0x1ebc8e76, module.fillColor(Blocks.ANCIENT_DEBRIS));
        assertEquals(0xffbb859f, module.outlineColor(Blocks.SPAWNER));
        assertEquals("Custom", module.tracerColorMode.get());
        module.fillColor.set(0x40223344); module.outlineColor.set(0x80556677);
        assertEquals(0x40223344, module.fillColor(Blocks.CHEST));
        assertEquals(0x80556677, module.outlineColor(Blocks.CHEST));
        module.tracerColor.set(0x12345678);
        assertEquals(0x12345678, module.tracerColor(Blocks.CHEST));
        module.tracerColorMode.set("Same as block");
        assertEquals(0x80556677, module.tracerColor(Blocks.CHEST));
    }
    @Test void typeOverridesDoNotSelectBlocksOrRebuildKnowledgeAndRoundTrip() throws Exception {
        BlockESPModule module = new BlockESPModule(); refresh(module);
        long revision = module.cache.renderRevision();
        module.fillColor.set(0x40223344); module.outlineColor.set(0x80556677);
        module.blockColors.put("chest", 0x80aabbcc);
        module.blockColors.put("diamond_block", 0xffabcdef);
        refresh(module);
        assertTrue(module.matches(Blocks.CHEST)); assertFalse(module.matches(Blocks.DIAMOND_BLOCK));
        assertEquals(revision, module.cache.renderRevision());
        assertEquals(0x20aabbcc, module.fillColor(Blocks.CHEST));
        assertEquals(0x40aabbcc, module.outlineColor(Blocks.CHEST));
        module.tracerColorMode.set("Same as block");
        assertEquals(0x40aabbcc, module.tracerColor(Blocks.CHEST));
        JsonObject json = new JsonObject(); module.settings().forEach(s -> SettingCodec.write(json, s));
        BlockESPModule restored = new BlockESPModule();
        restored.settings().forEach(s -> SettingCodec.read(json, s)); refresh(restored);
        assertEquals(module.fillColor(Blocks.CHEST), restored.fillColor(Blocks.CHEST));
        assertEquals(module.outlineColor(Blocks.CHEST), restored.outlineColor(Blocks.CHEST));
        assertEquals(module.tracerColor(Blocks.CHEST), restored.tracerColor(Blocks.CHEST));
        module.blockColors.remove("minecraft:chest"); refresh(module);
        assertEquals(0x40223344, module.fillColor(Blocks.CHEST));
    }
}
