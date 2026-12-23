package com.scrimmy.client.basefinding;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.scrimmy.client.basefinding.ActivityFlags.Kind.*;
import static com.scrimmy.client.basefinding.ActivityFlags.Mode.*;
import static org.junit.jupiter.api.Assertions.*;

class ActivityFlagsTest {
    private final ActivityFlags flags = new ActivityFlags();

    @BeforeAll static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void repeatedChangesCountOnceAndOnlyUnderground() {
        flags.record(new BlockPos(2, 0, 0), REDSTONE, 1);
        flags.record(new BlockPos(2, 1, 0), REDSTONE, 2);
        flags.record(new BlockPos(2, -1, 0), REDSTONE, 3);
        flags.record(new BlockPos(2, -1, 0), REDSTONE, 4);
        flags.record(new BlockPos(3, -1, 0), REMOVED, 5);
        var summary = flags.summarize(EAGER, 6).getFirst();
        assertEquals(2, summary.flags());
        assertEquals("2 flags, mixed changes", summary.label());
        assertTrue(flags.summarize(BALANCED, 6).isEmpty());
    }

    @Test void expirationFollowsMostRecentChangeAtEachPosition() {
        flags.record(new BlockPos(2, -1, 0), REMOVED, 0);
        flags.record(new BlockPos(3, -1, 0), REDSTONE, 1);
        flags.record(new BlockPos(2, -1, 0), PLACED, 2);
        long end = ActivityFlags.WINDOW_NANOS;
        var summary = flags.summarize(EAGER, end + 1).getFirst();
        assertEquals(1, summary.flags());
        assertEquals(PLACED, summary.majority());
        assertTrue(flags.summarize(EAGER, end + 2).isEmpty());
    }

    @Test void matchingLineAcrossChunkBorderHighlightsOnlyChunksWithChanges() {
        flags.record(new BlockPos(-2, -10, 0), REMOVED, 0);
        flags.record(new BlockPos(-1, -10, 0), REMOVED, 1);
        flags.record(new BlockPos(0, -10, 0), REMOVED, 2);
        for (var mode : ActivityFlags.Mode.values()) {
            var summaries = flags.summarize(mode, 3);
            assertEquals(2, summaries.size());
            assertTrue(summaries.contains(new ActivityFlags.Summary(-1, 0, 2, REMOVED)));
            assertTrue(summaries.contains(new ActivityFlags.Summary(0, 0, 1, REMOVED)));
        }
    }

    @Test void balancedShowsBentClustersAndCarefulFiltersFluid() {
        flags.record(new BlockPos(1, -10, 0), REMOVED, 0);
        flags.record(new BlockPos(2, -10, 0), REMOVED, 1);
        flags.record(new BlockPos(2, -11, 0), REMOVED, 2);
        assertEquals(3, flags.summarize(BALANCED, 3).getFirst().flags());
        assertTrue(flags.summarize(CAREFUL, 3).isEmpty());
        flags.clear();
        for (int x = 0; x < 3; x++) flags.record(new BlockPos(x, -10, 0), FLUID, 4);
        assertEquals(FLUID, flags.summarize(BALANCED, 5).getFirst().majority());
        assertTrue(flags.summarize(CAREFUL, 5).isEmpty());
    }
}
