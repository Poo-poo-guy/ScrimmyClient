package com.scrimmy.client.cave;

import com.scrimmy.client.trail.TrailMath;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CaveAnalysisTest {
    private static final int SIDE = 5, HEIGHT = 24, MIN_X = -2, MIN_Z = -1;
    private final CaveScanner.Snapshot[] chunks = new CaveScanner.Snapshot[SIDE * SIDE];
    private final byte[] faces = new byte[chunks.length];
    private final CaveAnalysis worker = new CaveAnalysis();

    @Test void routeCrossesChunkFacesAndKeepsItsMarkerWhenTheFrontierLoads() {
        gallery(-29, 15, -3);
        var before = analyze(5, 40, new long[0]).getFirst();
        assertTrue(TrailMath.x(before.point()) < 16);

        gallery(16, 43, -3);
        var after = analyze(5, 40, new long[]{before.point()}).getFirst();
        assertEquals(1, after.matches());
        assertTrue(TrailMath.x(after.point()) >= 16);
    }

    @Test void fluidsJoinCaveSystemsWithoutJoiningTheirGlideRoutes() {
        gallery(-29, -5, 4);
        gallery(0, 27, 4);
        assertEquals(2, analyze(5, 16, new long[0]).size());
        for (int x = -4; x < 0; x++) for (int y = 4; y <= 10; y++) for (int z = 5; z <= 12; z++) {
            put(x, y, z, false);
        }
        assertEquals(1, analyze(5, 16, new long[0]).size());
        assertTrue(analyze(5, 40, new long[0]).isEmpty());
    }

    @Test void cleanRectangularBendIsRejectedAcrossBothChunkAxes() {
        box(-27, 4, 14, 23, 8, 18);
        box(19, 4, -12, 23, 8, 18);
        assertTrue(analyze(5, 18, new long[0]).isEmpty());
    }

    @Test void minimumSizeAndLengthRejectTightPassagesAndPockets() {
        gallery(-29, 38, 4);
        box(10, 4, -12, 17, 12, -5);
        assertEquals(1, analyze(5, 40, new long[0]).size());
        assertTrue(analyze(9, 40, new long[0]).isEmpty());
        assertTrue(analyze(5, 100, new long[0]).isEmpty());
    }

    @Test void windingRouteOutranksANearerDeadEndChamber() {
        gallery(-24, 17, -12);
        gallery(-24, 17, 16);
        for (int z = -12; z <= 24; z++) {
            int edge = Math.floorMod(z, 2);
            box(-24 + edge, 4, z, -16 + Math.floorMod(z, 3), 10 + edge, z);
        }
        box(23, 4, -7, 42, 14, 7);
        Arrays.fill(faces, (byte) 15);
        var candidates = analyze(5, 16, new long[0]);
        assertEquals(2, candidates.size());
        assertTrue(TrailMath.x(candidates.getFirst().point()) < 23);
        assertEquals(1, analyze(5, 70, new long[0]).size());
    }

    @Test void aMissingNeighborRaisesTheScoreUntilItActuallyLoads() {
        gallery(-27, 15, 5);
        var missing = analyze(5, 32, new long[0]).getFirst();
        Arrays.fill(faces, (byte) 15);
        var loaded = analyze(5, 32, new long[0]).getFirst();
        assertTrue(missing.score() > loaded.score());
    }

    private List<CaveAnalysis.Candidate> analyze(int size, int length, long[] anchors) {
        // Supply new snapshot identities for fixture edits, as the live scanner does.
        CaveScanner.Snapshot[] copies = new CaveScanner.Snapshot[chunks.length];
        for (int i = 0; i < chunks.length; i++) {
            var chunk = chunks[i];
            if (chunk != null) copies[i] = new CaveScanner.Snapshot(chunk.x(), chunk.z(), 0,
                    chunk.open().clone(), chunk.dry().clone(), chunk.rock().clone());
        }
        var area = new CaveScanner.Area(MIN_X, MIN_Z, SIDE, 0, HEIGHT, copies, faces.clone());
        return worker.analyze(new CaveAnalysis.Request(area, size, length, 8, 29, 7, 0, anchors, (1 << anchors.length) - 1));
    }

    private void gallery(int from, int to, int z) {
        for (int x = from; x <= to; x++) {
            int edge = Math.floorMod(x, 2);
            box(x, 4, z + edge, x, 10 + edge, z + 8 + Math.floorMod(x, 3));
        }
    }

    private void box(int x1, int y1, int z1, int x2, int y2, int z2) {
        for (int x = x1; x <= x2; x++) for (int y = y1; y <= y2; y++) for (int z = z1; z <= z2; z++) {
            put(x, y, z, true);
        }
    }

    private void put(int x, int y, int z, boolean dry) {
        int cx = x >> 4, cz = z >> 4, index = (cz - MIN_Z) * SIDE + cx - MIN_X;
        if (chunks[index] == null) {
            short[] rock = new short[HEIGHT * 16];
            Arrays.fill(rock, (short) 0xffff);
            chunks[index] = new CaveScanner.Snapshot(cx, cz, 0, new short[rock.length], new short[rock.length], rock);
        }
        var chunk = chunks[index];
        int row = y * 16 + (z & 15), bit = 1 << (x & 15);
        chunk.rock()[row] &= (short) ~bit;
        chunk.open()[row] |= (short) bit;
        if (dry) chunk.dry()[row] |= (short) bit;
    }
}
