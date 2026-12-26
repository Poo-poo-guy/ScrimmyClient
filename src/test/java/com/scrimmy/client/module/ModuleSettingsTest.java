package com.scrimmy.client.module;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.*;
import com.scrimmy.client.module.visual.CustomSky;
import com.scrimmy.client.module.visual.reflections.Reflections;
import com.scrimmy.client.setting.BooleanSetting;
import com.scrimmy.client.setting.GroupSetting;
import java.util.HashMap;
import com.scrimmy.client.config.*;
import com.scrimmy.client.module.visual.BlockESPModule;
import com.scrimmy.client.module.client.PacketLab;
import com.scrimmy.client.module.visual.Island;
import com.scrimmy.client.module.visual.LuckyRoll;
import com.scrimmy.client.module.basefinding.SoundFinder;
import com.scrimmy.client.module.basefinding.ActivityLog;
import com.scrimmy.client.module.basefinding.ChunkFinderV2;
import org.junit.jupiter.api.Test;
import java.util.List;

class ModuleSettingsTest {
    @org.junit.jupiter.api.BeforeAll static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion(); net.minecraft.server.Bootstrap.bootStrap();
    }
    @Test void everyModuleHasASmallSetOfDocumentedControlsThatRoundTrips() {
        ModuleManager source = new ModuleManager(), target = new ModuleManager();
        for (int i = 0; i < source.all().size(); i++) {
            Module module = source.all().get(i), restored = target.all().get(i);
            // V2 needs independently weighted features; tuning stays in collapsed groups.
            if (module instanceof ChunkFinderV2) assertTrue(module.settings().size() <= 21, module.name());
            else if (module instanceof Island island) {
                assertTrue(module.settings().stream().filter(island::settingVisible)
                        .filter(s -> !s.key().startsWith("source:")).count() <= 42, module.name());
                island.islandStyle.set("Slim");
                assertTrue(module.settings().stream().filter(island::settingVisible)
                        .filter(s -> !s.key().startsWith("source:")).count() <= 21, module.name());
                island.islandStyle.set("Classic");
            }
            else if (module instanceof CustomSky) {
                assertEquals(List.of("Sky", "Horizon", "Planet", "Aurora"), module.settings().stream()
                        .filter(GroupSetting.class::isInstance).map(s -> s.label()).toList());
            } else if (module instanceof Reflections) {
                var controlsPerSection = new HashMap<GroupSetting, Integer>();
                for (var setting : module.settings()) {
                    if (!(setting instanceof GroupSetting))
                        assertTrue(controlsPerSection.merge(setting.group(), 1, Integer::sum) <= 6, module.name());
                }
            } else if (module instanceof PacketLab) assertEquals(16, module.settings().size());
            else if (module instanceof LuckyRoll) assertEquals(8, module.settings().size());
            else if (!(module instanceof SoundFinder) && !(module instanceof ActivityLog))
                assertTrue(module.settings().size() <= (module instanceof BlockESPModule ? 13 : 6), module.name());
            JsonObject values = new JsonObject();
            module.settings().forEach(s -> {
                if (!(module instanceof CustomSky && s instanceof GroupSetting))
                    assertNotEquals(s.label(), s.tooltip(), module.name() + ": " + s.label());
                SettingCodec.write(values, s);
            });
            values.addProperty("removedInternalTuning", "broken");
            restored.beginRestore(); restored.settings().forEach(s -> SettingCodec.read(values, s)); restored.endRestore();
            for (int j = 0; j < module.settings().size(); j++)
                assertEquals(module.settings().get(j).get(), restored.settings().get(j).get(), module.name());
        }
    }
    @Test void horizonGlowFollowsAuroraUntilCustomAndHazeStaysModerate() {
        CustomSky module = new CustomSky();
        var sky = module.aurora;
        assertFalse(sky.settingVisible(sky.horizonColor));
        sky.preset.set("Green");
        float[] green = sky.horizonRgb();
        assertTrue(green[1] > green[0] && green[1] > green[2]);
        sky.horizonMode.set("Custom");
        assertTrue(sky.settingVisible(sky.horizonColor));
        sky.horizonColor.set(0xffff0000);
        sky.horizonIntensity.set(50.0);
        assertArrayEquals(new float[] {0.5f, 0, 0}, sky.horizonRgb(), 1e-6f);
        sky.horizon.set(false);
        assertFalse(sky.horizonActive());

        var haze = com.scrimmy.client.render.HorizonHaze.of(192, sky.horizonHaze.get().floatValue() / 100);
        assertEquals(0.35f, (192 - haze.start()) / (haze.end() - haze.start()), 1e-5f);
    }
    @Test void customSkyPaletteEditsSwitchToCustomAndSurviveRestore() {
        CustomSky module = new CustomSky();
        int gold = module.planet.get();
        module.preset.set("Ice Giant");
        assertNotEquals(gold, module.planet.get());
        int ice = module.planet.get();
        module.rings.set(0x806699bb);
        assertEquals("Custom", module.preset.get());

        JsonObject values = new JsonObject();
        module.settings().forEach(s -> SettingCodec.write(values, s));
        CustomSky restored = new CustomSky();
        restored.beginRestore();
        restored.settings().forEach(s -> SettingCodec.read(values, s));
        restored.endRestore();
        assertEquals("Custom", restored.preset.get());
        assertEquals(ice, restored.planet.get());
        assertEquals(0x806699bb, restored.rings.get());
        restored.preset.set("Gold Giant");
        assertEquals(gold, restored.planet.get());
        assertEquals(restored.rings.defaultValue(), restored.rings.get());
    }
    @Test void auroraKeepsItsOwnToggleAndCustomPaletteOnRestore() {
        CustomSky module = new CustomSky();
        assertTrue(module.showPlanet.get());
        assertTrue(module.aurora.enabled.get());
        assertEquals("Medium", module.aurora.quality.get());
        assertEquals(module.settings().size(), module.settings().stream().map(s -> s.key()).distinct().count());
        assertFalse(module.aurora.settingVisible(module.aurora.base));

        module.showPlanet.set(false);
        module.aurora.enabled.set(true);
        module.aurora.preset.set("Custom");
        module.aurora.base.set(0xffcc88dd);
        JsonObject json = new JsonObject();
        module.settings().forEach(s -> SettingCodec.write(json, s));

        CustomSky restored = new CustomSky();
        restored.beginRestore();
        restored.settings().forEach(s -> SettingCodec.read(json, s));
        restored.endRestore();
        assertFalse(restored.showPlanet.get());
        assertTrue(restored.aurora.enabled.get());
        assertTrue(restored.aurora.settingVisible(restored.aurora.base));
        assertEquals(0xffcc88dd, restored.aurora.base.get());
    }
    @Test void customSkyMigratesBothGenerationsOfStarSettings() {
        JsonObject legacy = JsonParser.parseString("""
                {"density":0.4,"auroraDensity":72,"auroraStars":false,"auroraMeteors":true,
                 "auroraFrequency":8,"auroraDetail":30,"auroraAlways":true,"otherDimensions":true,"showPlanet":false}
                """).getAsJsonObject();
        var values = ModuleSettings.migrate("CustomSky", legacy);
        assertEquals(72, values.get("skyStarDensity").getAsInt());
        CustomSky restored = new CustomSky();
        restored.beginRestore();
        restored.settings().forEach(s -> SettingCodec.read(values, s));
        restored.endRestore();
        assertFalse(restored.showPlanet.get());
        assertFalse(restored.aurora.stars.get());
        assertTrue(restored.aurora.meteors.get());
        assertEquals(8.0, restored.aurora.frequency.get());
        assertEquals(30.0, restored.aurora.legacyDetail.get());
        assertFalse(restored.aurora.settingVisible(restored.aurora.legacyDetail));
        assertTrue(restored.settings().stream().noneMatch(s -> s.key().equals("auroraAlways") || s.key().equals("otherDimensions")));

        legacy.remove("auroraDensity");
        assertEquals(40, ModuleSettings.migrate("CustomSky", legacy).get("skyStarDensity").getAsInt());
        legacy.addProperty("skyStarDensity", 90);
        assertEquals(90, ModuleSettings.migrate("CustomSky", legacy).get("skyStarDensity").getAsInt());
        assertFalse(ModuleSettings.migrate("Reflections", legacy).has("skyStars"));
    }
    @Test void customSkyQualityAndLightOverridesRoundTrip() {
        CustomSky module = new CustomSky();
        assertEquals("High", module.quality.get());
        module.quality.set("Low");
        JsonObject settings = new JsonObject();
        SettingCodec.write(settings, module.quality);

        JsonObject light = new JsonObject();
        light.addProperty("lightAzimuth", 65);
        light.addProperty("lightElevation", -20);
        module.extraConfig(light);
        CustomSky restored = new CustomSky();
        SettingCodec.read(settings, restored.quality);
        restored.extraConfig(module.extraConfig());
        assertEquals("Low", restored.quality.get());
        assertEquals(65.0, restored.lightAzimuth.get());
        assertEquals(-20.0, restored.lightElevation.get());
    }
    @Test void packetLabNeverResumesARecordingFromConfig() {
        var module = new PacketLab();
        assertFalse(module.enabled());
        var values = new JsonObject();
        values.addProperty("recording", true);
        module.beginRestore();
        module.settings().forEach(setting -> SettingCodec.read(values, setting));
        module.endRestore();
        assertEquals(false, module.settings().stream().filter(setting -> setting.key().equals("recording")).findFirst().orElseThrow().get());
    }
    @Test void packetLabScannerTogglesDefaultOffAndRoundTripWhenEnabled() {
        var module = new PacketLab();
        var restored = new PacketLab();
        var values = new JsonObject();
        for (String key : List.of("sideChannelScanner", "sideChannelRawCsv")) {
            var setting = (BooleanSetting) module.settings().stream().filter(s -> s.key().equals(key)).findFirst().orElseThrow();
            assertFalse(setting.get());
            setting.set(true);
            SettingCodec.write(values, setting);
        }
        restored.beginRestore();
        restored.settings().forEach(setting -> SettingCodec.read(values, setting));
        restored.endRestore();
        for (String key : List.of("sideChannelScanner", "sideChannelRawCsv")) {
            assertEquals(true, restored.settings().stream().filter(s -> s.key().equals(key)).findFirst().orElseThrow().get());
        }
    }
    @Test void tracerOriginDefaultsToCrosshairAndRestoresBothModes() {
        BlockESPModule module = new BlockESPModule();
        assertEquals("Crosshair", module.tracerOrigin.get());
        module.tracerOrigin.set("Feet");
        JsonObject values = new JsonObject(); SettingCodec.write(values, module.tracerOrigin);
        BlockESPModule restored = new BlockESPModule(); SettingCodec.read(values, restored.tracerOrigin);
        assertEquals("Feet", restored.tracerOrigin.get());
        module.tracerOrigin.set("Crosshair"); SettingCodec.write(values, module.tracerOrigin);
        SettingCodec.read(values, restored.tracerOrigin); assertEquals("Crosshair", restored.tracerOrigin.get());
    }
    @Test void legacyBlockSwitchesMergeIncludingAnExplicitlyEmptySelection() {
        BlockESPModule module = new BlockESPModule();
        JsonObject old = new JsonObject();
        for (int i = 0; i < 7; i++) old.addProperty("group" + i, false);
        JsonObject values = ModuleSettings.migrate(module.name(), old);
        for (var s : module.settings()) SettingCodec.read(values, s);
        assertEquals(List.of(), module.groups.get());
        old.addProperty("group1", true); old.addProperty("group4", true);
        values = ModuleSettings.migrate(module.name(), old);
        SettingCodec.read(values, module.groups);
        assertEquals(List.of("Ores", "Portals"), module.groups.get());
    }
    @Test void currentMergedSelectionWinsOverOldSwitchesAndModuleEnableIsSafe() {
        JsonObject old = new JsonObject(); old.addProperty("group0", true);
        JsonArray selected = new JsonArray(); selected.add("Beds"); old.add("blockGroups", selected);
        BlockESPModule module = new BlockESPModule();
        SettingCodec.read(ModuleSettings.migrate(module.name(), old), module.groups);
        assertEquals(List.of("Beds"), module.groups.get());
        assertFalse(ModuleSettings.bool(new JsonObject(), "cfEnabled", false));
        old.add("cfEnabled", new JsonObject()); assertTrue(ModuleSettings.bool(old, "cfEnabled", true));
    }
}
