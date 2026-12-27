package com.scrimmy.client.finder;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class IdAgeTrackerTest {
    private final IdAgeTracker tracker = new IdAgeTracker();

    private IdAgeTracker.Site see(int id, boolean mob, long chunk, double x) {
        return tracker.entity(id, UUID.randomUUID(), mob, chunk, x, 64, 0, 100, 60_000);
    }

    private void warmUp() {
        see(5000, false, 0, 0);
        tracker.tick(0);
        tracker.chunk(1, 60_000);
    }

    @Test void oldMobsFormASiteAndFreshOnesDoNot() {
        warmUp();
        assertNull(see(5010, true, 1, 0));
        assertNull(see(1000, false, 1, 0), "only mobs count");
        var site = see(1001, true, 1, 0);
        assertNotNull(site);
        assertSame(site, see(1002, true, 1, 40));
        assertEquals(2, site.count());
        assertEquals(20, site.x());
        assertEquals(140, site.radius(160));
    }

    @Test void nothingIsOldBeforeThereIsHistory() {
        see(5000, false, 0, 0);
        tracker.tick(0);
        tracker.chunk(1, 1000);
        assertNull(see(1000, true, 1, 0));
    }

    @Test void theFirstChunkArrivalIsKept() {
        see(5000, false, 0, 0);
        tracker.tick(0);
        tracker.chunk(1, 1000);
        tracker.chunk(1, 60_000);
        assertNull(see(1000, true, 1, 0));
    }

    @Test void randomIdsAreRecognisedAndIgnored() {
        warmUp();
        int[] ids = {1_972_372_212, 178_443_822, 349_683_614, 725_723_154, 625_685_172, 90_000_000,
                1_500_000_000, 40_000};
        for (int id : ids) see(id, true, 1, 0);
        assertTrue(tracker.scrambled());
        assertTrue(tracker.sites().isEmpty());
    }

    @Test void sitesExpire() {
        warmUp();
        see(1000, true, 1, 0);
        tracker.expire(200_000, 60_000);
        assertTrue(tracker.sites().isEmpty());
    }
}
