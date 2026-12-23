package com.scrimmy.client.basefinding;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static com.scrimmy.client.basefinding.ActivityFlags.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class ActivityPlateHistoryTest {
    @BeforeAll static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private final ActivityPlateHistory history = new ActivityPlateHistory();

    @Test void expirationKeepsTheLastActivitySnapshotAndDoesNotRestartTheHold() {
        var flags = new ActivityFlags();
        flags.record(new BlockPos(0, -2, 0), REDSTONE, 0);
        flags.record(new BlockPos(1, -2, 0), REDSTONE, seconds(2));
        long hold = seconds(60);
        var live = update(flags.summarize(ActivityFlags.Mode.EAGER, seconds(3)), 3, hold).getFirst();
        assertEquals("2 flags - redstone", live.summary().label());
        assertEquals("", live.age());
        assertEquals(seconds(62), live.fadeAt());

        var expiring = update(flags.summarize(ActivityFlags.Mode.EAGER, seconds(11)), 11, hold).getFirst();
        assertEquals("1 flag - redstone", expiring.summary().label());
        assertEquals(live.fadeAt(), expiring.fadeAt());

        var held = update(flags.summarize(ActivityFlags.Mode.EAGER, seconds(44)), 44, hold).getFirst();
        assertEquals("2 flags - redstone", held.summary().label());
        assertEquals("42s ago", held.age());
        assertEquals(1f, ActivityPlateHistory.Display.opacity(seconds(62), held.fadeAt()));
        assertEquals(.5f, ActivityPlateHistory.Display.opacity(seconds(62) + seconds(1) / 2, held.fadeAt()), .001f);
        assertTrue(update(List.of(), 63, hold).isEmpty());
    }

    @Test void newQualifiedActivityRestartsTheHoldAndUpdatesTheLabel() {
        long hold = seconds(30);
        update(List.of(new ActivityFlags.Summary(0, 0, 3, REDSTONE, 0)), 0, hold);
        var held = update(List.of(), 20, hold).getFirst();
        assertEquals("20s ago", held.age());
        var fresh = update(List.of(new ActivityFlags.Summary(0, 0, 2, REMOVED, seconds(25))), 25, hold).getFirst();
        assertEquals("", fresh.age());
        assertEquals("2 flags - removed", fresh.summary().label());
        assertEquals(seconds(55), fresh.fadeAt());
    }

    @Test void areaModeForgetsOutOfRangePlatesAndTimedModeRemembersThem() {
        var summary = new ActivityFlags.Summary(0, 0, 3, REDSTONE, 0);
        long area = ActivityPlateHistory.UNTIL_LEAVE;
        update(List.of(summary), 0, area);
        assertEquals("3m ago", update(List.of(), 180, area).getFirst().age());
        assertTrue(history.refresh(List.of(), seconds(181), area, 16, 0, 4, key -> true).isEmpty());
        assertTrue(update(List.of(), 182, area).isEmpty());

        long hold = seconds(300);
        update(List.of(summary), 0, hold);
        assertTrue(history.refresh(List.of(), seconds(181), hold, 16, 0, 4, key -> false).isEmpty());
        assertEquals("3m ago", update(List.of(), 182, hold).getFirst().age());
        history.clear();
        assertTrue(update(List.of(), 183, hold).isEmpty());
    }

    @Test void displayAndHistoryAreBoundedAndOldestSnapshotsAreEvicted() {
        var summaries = new ArrayList<ActivityFlags.Summary>();
        for (int i = 0; i <= ActivityPlateHistory.MAX_RETAINED; i++)
            summaries.add(new ActivityFlags.Summary(i, 0, 1, REDSTONE, i));
        var active = history.refresh(summaries, seconds(1), seconds(60), 0, 0, 300, key -> true);
        assertEquals(ActivityPlateHistory.MAX_VISIBLE, active.size());
        assertEquals(1, active.getFirst().summary().chunkX());
        assertTrue(update(List.of(), 12, seconds(60)).stream().noneMatch(d -> d.summary().chunkX() == 0));
    }

    private List<ActivityPlateHistory.Display> update(List<ActivityFlags.Summary> qualified, int now, long hold) {
        return history.refresh(qualified, seconds(now), hold, 0, 0, 8, key -> true);
    }

    private static long seconds(long value) { return TimeUnit.SECONDS.toNanos(value); }
}
