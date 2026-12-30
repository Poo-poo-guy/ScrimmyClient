package com.scrimmy.client.island;

import com.scrimmy.client.module.visual.Island;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.config.SettingCodec;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IslandSettingsTest {
    @Test void sourceMutesAndAllControlsPersistIncludingUnknownSources() {
        Island source = new Island(), restored = new Island();
        assertEquals(Category.VISUAL,source.category()); assertFalse(source.enabled()); assertFalse(source.sound.get());
        for (String name : new String[]{"DrillTrail", "ActivityLog", "AutoTotem", "LuckyRoll", "Fortune"}) {
            var setting = source.settings().stream().filter(s -> s.key().equals("source:" + name)).findFirst().orElseThrow();
            assertEquals("sources", setting.group().key());
            assertEquals(true, setting.get());
        }
        source.registerSource("DrillTrail").set(false);
        source.registerSource("LuckyRoll").set(false);
        source.style.set("Solid"); source.idle.set("Always visible"); source.horizontal.set(-22.0); source.screens.set(false);
        assertEquals("Classic", source.islandStyle.get());
        assertFalse(source.settingVisible(source.slimHideIdle));
        int themeAccent = source.slimAccent.get();
        assertEquals(0, themeAccent >>> 24);
        source.islandStyle.set("Slim");
        source.slimHideIdle.set(true);
        source.stripItems[1].set(true);
        source.slimBackground.set(40.0);
        source.slimAccent.set(0xff77c4a0);
        source.slimSpeed.set(1.25);
        source.slimRoundness.set(75.0);
        source.scale.set(1.5);
        assertTrue(source.settingVisible(source.slimHideIdle));
        assertTrue(source.settingVisible(source.style));
        assertTrue(source.settingVisible(source.logo));
        assertFalse(source.settingVisible(source.vertical));
        assertFalse(source.settingVisible(source.widgets[0]));
        assertTrue(source.settingVisible(source.scale));
        assertTrue(source.settingVisible(source.registerSource("DrillTrail")));
        JsonObject settings = new JsonObject(); source.settings().forEach(s -> SettingCodec.write(settings,s));
        restored.settings().forEach(s -> SettingCodec.read(settings,s)); restored.extraConfig(source.extraConfig());
        assertFalse(restored.registerSource("DrillTrail").get()); assertTrue(restored.registerSource("New module").get());
        assertFalse(restored.registerSource("LuckyRoll").get());
        assertEquals("Solid",restored.style.get()); assertEquals("Always visible",restored.idle.get());
        assertEquals(-22,restored.horizontal.get()); assertFalse(restored.screens.get());
        assertEquals("Slim", restored.islandStyle.get());
        assertTrue(restored.slimHideIdle.get());
        assertTrue(restored.stripItems[0].get());
        assertTrue(restored.stripItems[1].get());
        assertFalse(restored.stripItems[2].get());
        assertEquals(40.0, restored.slimBackground.get());
        assertEquals(0xff77c4a0, restored.slimAccent.get());
        assertEquals(1.25, restored.slimSpeed.get(), .00001);
        assertEquals(75.0, restored.slimRoundness.get());
        assertEquals(1.5, restored.scale.get(), .00001);
    }
    @Test void savedSourceOfARemovedModuleIsNotRestored() {
        Island module = new Island(); JsonObject saved = new JsonObject(); saved.addProperty("ChunkFinder", false);
        module.extraConfig(saved);
        assertTrue(module.settings().stream().noneMatch(s -> s.key().equals("source:ChunkFinder")));
    }
    @Test void disableClearsPendingWorkAndSourceMuteRemovesActiveMessages() {
        Island module = new Island(); module.enabled(true); long epoch = module.epoch;
        module.registerSource("Test");
        module.queue.post("test","Test",IslandQueue.Type.WARNING,"Low totems","",null,1,5,0,System.nanoTime()*1e-9);
        module.registerSource("Test").set(false); assertNull(module.queue.active);
        module.queue.post("test","Test",IslandQueue.Type.INFO,"Test","",null,1,5,0,0);
        module.enabled(false); assertFalse(module.accepting); assertTrue(module.epoch > epoch); assertNull(module.queue.active);
    }
}
