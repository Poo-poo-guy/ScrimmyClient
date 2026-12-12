package com.scrimmy.client.hud;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class HudLayoutTest {
    private static final float TOLERANCE = .001f;

    @AfterEach void clearPositions() { HudLayout.reset(); }

    @Test void missingPositionsAndResetUseTheCurrentLegacyDefaults() {
        var element = HudLayout.register("defaults_test", "Defaults",
                (bounds, sw, sh) -> bounds.set(sw - 108, sh - 57, 100, 50));
        var bounds = new HudLayout.Bounds();
        HudLayout.load(new JsonObject());
        element.bounds(bounds, 800, 450);
        assertFalse(element.customized());
        assertEquals(692, bounds.x, TOLERANCE);
        assertEquals(393, bounds.y, TOLERANCE);

        assertFalse(element.move(bounds.x, bounds.y, bounds, 800, 450));
        assertTrue(element.move(33, 45, bounds, 800, 450));
        assertTrue(element.reset());
        assertTrue(HudLayout.save().isEmpty());
        element.bounds(bounds, 400, 225);
        assertEquals(292, bounds.x, TOLERANCE);
        assertEquals(168, bounds.y, TOLERANCE);
    }

    @Test void cornerAnchorsRoundTripAndClampWhenTheViewportShrinks() {
        var element = HudLayout.register("corner_test", "Corner",
                (bounds, sw, sh) -> bounds.set(0, 0, 100, 50));
        var bounds = new HudLayout.Bounds();
        element.bounds(bounds, 800, 450);
        element.move(684, 376, bounds, 800, 450);
        JsonObject saved = HudLayout.save();
        saved.add("corrupt_test", JsonParser.parseString("{column:0,row:0,offsetX:'NaN',offsetY:0}"));
        HudLayout.load(saved);

        assertFalse(HudLayout.save().has("corrupt_test"));
        element.bounds(bounds, 400, 225);
        assertEquals(284, bounds.x, TOLERANCE);
        assertEquals(151, bounds.y, TOLERANCE);
        element.bounds(bounds, 80, 60);
        assertEquals(0, bounds.x, TOLERANCE);
        assertEquals(0, bounds.y, TOLERANCE);
        assertEquals(.8, bounds.scale, TOLERANCE);
        assertEquals(80, bounds.width, TOLERANCE);
        assertEquals(40, bounds.height, TOLERANCE);
    }

    @Test void centerAnchorsFollowBothScreenAxes() {
        var element = HudLayout.register("center_test", "Center",
                (bounds, sw, sh) -> bounds.set(0, 0, 60, 30));
        var bounds = new HudLayout.Bounds();
        element.bounds(bounds, 600, 400);
        element.move(278, 177, bounds, 600, 400);
        element.bounds(bounds, 800, 600);
        assertEquals(378, bounds.x, TOLERANCE);
        assertEquals(277, bounds.y, TOLERANCE);
    }

    @Test void anIslandPlacedAgainstAnEdgeGrowsAroundItsOwnCenter() {
        var element = HudLayout.register("island_test", "Island",
                (bounds, sw, sh) -> bounds.set(sw / 2f - 30, 8, 60, 30), true);
        var bounds = new HudLayout.Bounds();
        element.bounds(bounds, 800, 450);
        element.move(0, 200, bounds, 800, 450);

        var quiet = element.place(800, 450, 60, 30);
        assertEquals(30, quiet.x + quiet.width / 2, TOLERANCE);
        assertEquals(215, quiet.y + quiet.height / 2, TOLERANCE);
        var expanded = element.place(800, 450, 180, 62);
        assertEquals(30, expanded.x + expanded.width / 2, TOLERANCE);
        assertEquals(215, expanded.y + expanded.height / 2, TOLERANCE);
        assertEquals(0, expanded.x, TOLERANCE);
    }
}
