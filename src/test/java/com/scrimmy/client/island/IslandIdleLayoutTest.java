package com.scrimmy.client.island;

import com.scrimmy.client.animation.Animation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IslandIdleLayoutTest {
    private final IslandIdleLayout layout = new IslandIdleLayout();
    private final float[] widths = {27.5f, 35, 40, 120, 9, 60, 75, 38, 42};
    private final int[] order = {0, 1, 2, 3, 4, 5, 6, 7, 8};

    @Test void clockLogoAndFpsHaveOnlyEqualGapsAndEvenPadding() {
        layout.update(18, widths, order, 2);
        assertEquals(136.5f, layout.width(false, false));
        assertEquals(14, layout.widgetX(0, false) - 18);
        assertEquals(14, layout.widgetX(1, false) - layout.widgetX(0, false) - widths[0]);
        float left = -layout.width(false, false)/2 + 14;
        float right = left + layout.widgetX(1, false) + widths[1];
        assertEquals(14, layout.width(false, false)/2 - right);
    }

    @Test void removingLogoOrWidgetsRemovesTheirSpacingToo() {
        layout.update(0, widths, order, 2);
        assertEquals(104.5f, layout.width(false, false));
        assertEquals(0, layout.widgetX(0, false));
        order[0] = 3;
        layout.update(0, widths, order, 1);
        assertEquals(148, layout.width(false, false));
        layout.update(18, widths, order, 0);
        assertEquals(60, layout.width(false, false));
        layout.update(0, widths, order, 0);
        assertEquals(60, layout.width(false, false));
    }

    @Test void unavailableValuesDoNotQualifyAsVisibleContent() {
        for (String value : new String[]{null, "", "  ", "n/a", "Ping n/a", "Weather n/a", "XYZ n/a"})
            assertFalse(IslandIdleLayout.hasContent(value));
        for (String value : new String[]{"0 ms", "Clear", "0 FPS", "Totems 0", "9:59 AM"})
            assertTrue(IslandIdleLayout.hasContent(value));
        // A hidden, wide entry does not affect the fitted row.
        order[0] = 0; order[1] = 1;
        layout.update(18, widths, order, 2);
        widths[3] = 1000;
        layout.update(18, widths, order, 2);
        assertEquals(136.5f, layout.width(false, false));
    }

    @Test void textGrowthAndFontChangesUseNewMetricsWithoutSlotGaps() {
        layout.update(18, widths, order, 2);
        float original = layout.width(false, false);
        widths[0] += 5; // 9:59 -> 10:00
        widths[1] += 6; // 99 -> 100 FPS
        layout.update(18, widths, order, 2);
        assertEquals(original + 11, layout.width(false, false));
        assertEquals(14, layout.widgetX(1, false) - layout.widgetX(0, false) - widths[0]);
        widths[0] -= 5; widths[1] -= 6;
        layout.update(18, widths, order, 2);
        assertEquals(original, layout.width(false, false));
        for (int i = 0; i < 2; i++) widths[i] *= 1.5f;
        layout.update(27, widths, order, 2);
        assertEquals(176.75f, layout.width(false, false));
    }

    @Test void rotationFitsVisibleLabelsAndPeekFitsAllItsRows() {
        order[1] = 3;
        layout.update(18, widths, order, 2);
        layout.select(1, 5);
        assertEquals(87.5f, layout.width(true, false));
        assertEquals(148, layout.width(true, true));
        layout.select(5.1, 5); // Previous and next labels both still visible.
        assertEquals(180, layout.width(true, false));
        assertTrue(layout.transition() > 0 && layout.transition() < 1);
        layout.select(11, 5); // Wide label has finished fading out.
        assertEquals(87.5f, layout.width(true, false));
        assertEquals(221.5f, layout.width(false, true));
    }

    @Test void springRetargetsFromNotificationToTheLatestIdleSize() {
        layout.update(18, widths, order, 2);
        Animation panel = new Animation(layout.width(false, false));
        float growing = panel.spring(240, 1.0/60, 19, .78);
        assertTrue(growing > 136.5f && growing < 240);
        for (int i = 0; i < 120; i++) panel.spring(240, 1.0/60, 19, .78);
        widths[0] += 5;
        layout.update(18, widths, order, 1); // Settings/content change during notification.
        assertEquals(240, panel.value(), .001);
        float target = layout.width(false, false);
        float shrinking = panel.spring(target, 1.0/60, 19, .78);
        assertTrue(shrinking > target && shrinking < 240);
        for (int i = 0; i < 120; i++) panel.spring(target, 1.0/60, 19, .78);
        assertEquals(target, panel.value(), .001);
    }

    @Test void resizingStaysSymmetricAroundTheAnchorAtEveryScale() {
        for (float scale : new float[]{.5f, 1, 2}) {
            float anchor = IslandIdleLayout.anchor(800, 100, scale);
            assertEquals(500, anchor);
            layout.update(18, widths, order, 2);
            float small = layout.width(false, false);
            layout.update(18, widths, order, 4);
            float large = Math.min(IslandIdleLayout.available(800, anchor, scale), layout.width(false, false));
            float leftGrowth = (anchor-small*scale/2) - (anchor-large*scale/2);
            float rightGrowth = (anchor+large*scale/2) - (anchor+small*scale/2);
            assertEquals(leftGrowth, rightGrowth, .001);
            float edge = IslandIdleLayout.anchor(800, 500, scale);
            assertEquals(60, IslandIdleLayout.available(800, edge, scale));
        }
    }
}
