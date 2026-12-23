package com.scrimmy.client.seedlab;

import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.BitSet;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SeedLabFindingsTest {
    private static final ChunkPos POS = new ChunkPos(-12, 9);

    @Test void detectsOneByThreeShaftsBetweenLegacySamplesInBothOrientations() {
        for (boolean alongX : new boolean[]{true, false}) {
            var air = new BitSet();
            for (int offset = 0; offset < 3; offset++)
                fill(air, alongX ? 13 + offset : 1, -64, 62, alongX ? 1 : 13 + offset);
            var findings = compare(solidTerrain(), air);
            assertEquals(0, findings.cavities());
            assertEquals(1, findings.shafts());
            assertEquals(127, findings.shaftMaxHeight());
            int x = POS.getBlockX(alongX ? 13 : 1);
            int z = POS.getBlockZ(alongX ? 1 : 13);
            assertEquals(x + ";-64;" + z, findings.examples());
        }
    }

    @Test void preservesLegacyCavitySpacingAndSurfaceBuffer() {
        var air = new BitSet();
        fill(air, 2, 48, 65, 2);
        fill(air, 3, 0, 0, 2);
        var solid = solidTerrain();
        solid.clear(SeedLabSample.index(2, 50, 2));

        var findings = compare(solid, air);

        assertEquals(5, findings.cavities());
        assertEquals(48, findings.cavityMinY());
        assertEquals(58, findings.cavityMaxY());
        assertEquals(5, findings.examples().split("\\|").length);
    }

    @Test void rejectsWideFootprintsAndStopsAtNaturalAirOrServerSentBlocks() {
        var air = new BitSet();
        for (int z = 0; z < 2; z++) {
            for (int x = 0; x < 2; x++) fill(air, x, 0, 23, z);
        }
        fill(air, 4, 0, 22, 4);
        fill(air, 8, 0, 22, 8);
        var solid = solidTerrain();
        solid.clear(SeedLabSample.index(4, 11, 4));
        air.clear(SeedLabSample.index(8, 11, 8));
        fill(air, 10, 0, 11, 10);

        var findings = compare(solid, air);

        assertEquals(1, findings.shafts());
        assertEquals(12, findings.shaftMaxHeight());
    }

    @Test void doesNotJoinRunsAcrossPackedColumnBoundaries() {
        var air = new BitSet();
        fill(air, 0, 314, 319, 0);
        fill(air, 1, -64, -59, 0);
        fill(air, 15, 0, 11, 0);
        fill(air, 0, 0, 11, 1);
        assertEquals(2, compare(solidTerrain(), air).shafts());
    }

    @Test void detectsNarrowSectionAboveAWideRoom() {
        var air = new BitSet();
        for (int z = 2; z < 5; z++) fill(air, 2, 0, 79, z);
        for (int z = 2; z < 5; z++) fill(air, 3, 0, 15, z);

        var findings = compare(solidTerrain(), air);

        assertEquals(1, findings.shafts());
        assertEquals(64, findings.shaftMaxHeight());
    }

    private static SeedLabFindings compare(BitSet solid, BitSet air) {
        var surface = new int[SeedLabSample.COLUMNS];
        Arrays.fill(surface, 63);
        return SeedLabFindings.compare(new SeedLabSample(POS, surface, solid), new SeedLabSample(POS, surface, air));
    }

    private static BitSet solidTerrain() {
        BitSet solid = new BitSet();
        solid.set(0, SeedLabSample.WIDTH * SeedLabSample.WIDTH * SeedLabSample.HEIGHT);
        return solid;
    }

    private static void fill(BitSet blocks, int x, int minY, int maxY, int z) {
        blocks.set(SeedLabSample.index(x, minY, z), SeedLabSample.index(x, maxY, z) + 1);
    }
}
