package com.scrimmy.client.render;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BlockEspClipTest {
    private static final float NEAR = .05f;

    @Test void clipsEitherEndpointBeforePerspectiveDivision() {
        Vector3f a = new Vector3f(0, 0, -.15f), b = new Vector3f(3, -2, 1);
        assertTrue(BlockEspClip.line(a, b, NEAR));
        assertEquals(-NEAR, b.z);
        assertEquals(3 * (.15-.05)/1.15, b.x, .000001);
        assertEquals(-2 * (.15-.05)/1.15, b.y, .000001);
        Vector3f c = new Vector3f(3, -2, 1), d = new Vector3f(0, 0, -.15f);
        assertTrue(BlockEspClip.line(c, d, NEAR));
        assertEquals(b, c); assertEquals(a, d);
    }

    @Test void rejectsBothBehindAndKeepsFrontAndOnPlaneSegments() {
        assertFalse(BlockEspClip.line(new Vector3f(2, 1, 1), new Vector3f(0, -2, 0), NEAR));
        assertFalse(BlockEspClip.line(new Vector3f(0, 0, -.01f), new Vector3f(1, 0, -.02f), NEAR));
        Vector3f a = new Vector3f(0, 1, -NEAR), b = new Vector3f(1, -1, -NEAR);
        assertTrue(BlockEspClip.line(a, b, NEAR));
        assertEquals(new Vector3f(0, 1, -NEAR), a);
        assertEquals(new Vector3f(1, -1, -NEAR), b);
        assertTrue(BlockEspClip.line(new Vector3f(0, 0, -.15f), new Vector3f(0, 0, 1), NEAR));
    }

    @Test void boxRejectionIsOnlyTheNearPlaneIncludingStraddlingAndOffScreenBoxes() {
        Matrix4f view = new Matrix4f();
        assertTrue(BlockEspClip.boxInFront(view, 0, 0, -4, NEAR));
        assertFalse(BlockEspClip.boxInFront(view, 0, 0, 4, NEAR));
        assertTrue(BlockEspClip.boxInFront(view, 0, 0, .45f, NEAR));
        assertFalse(BlockEspClip.boxInFront(view, 0, 0, .46f, NEAR));
        assertTrue(BlockEspClip.boxInFront(view, 10000, 0, -1, NEAR));
        assertTrue(BlockEspClip.boxInFront(view, 0, 10000, -1, NEAR));
        assertTrue(BlockEspClip.boxInFront(view, 0, -10000, -1, NEAR));
    }

    @Test void walkthroughTurnVerticalLookAndWalkingThroughUseWorldAnchors() {
        Matrix4f projection = new Matrix4f().perspective((float)Math.toRadians(75), 16f/9, NEAR, 512);
        assertEquals(NEAR, BlockEspClip.nearPlane(projection), .000001);
        BlockEspCamera.captureProjection(projection);
        BlockEspCamera frame = new BlockEspCamera();
        Vector3f end = new Vector3f();
        for (int degrees : new int[]{0, 90, 180, 0}) {
            frame.update(new Quaternionf().rotationY((float)Math.toRadians(degrees)),
                0, 0, 0, 0, -1.62, 0, 0, 0, 0, false);
            assertEquals(degrees != 180, frame.boxInFront(0, 0, -4));
            Vector3f start = new Vector3f(frame.tracerStart).mulPosition(frame.modelView);
            end.set(0, 0, -4).mulPosition(frame.modelView);
            assertTrue(BlockEspClip.line(start, end, frame.nearPlane));
            assertTrue(start.z <= -NEAR); assertTrue(end.z <= -NEAR);
        }
        for (float height : new float[]{-4, 4}) {
            frame.update(new Quaternionf(), 0, 0, 0, 0, -1.62, 0, 0, 0, 0, false);
            assertTrue(frame.boxInFront(0, height, 0));
            frame.update(new Quaternionf().rotationX(height > 0 ? (float)Math.PI/2 : -(float)Math.PI/2),
                0, 0, 0, 0, -1.62, 0, 0, 0, 0, false);
            assertTrue(frame.boxInFront(0, height, 0));
            assertEquals(-4, end.set(0, height, 0).mulPosition(frame.modelView).z, .00001);
        }
        for (float cameraZ : new float[]{1, .1f, 0, -.4f, -.6f, -1}) {
            frame.update(new Quaternionf(), 0, 0, cameraZ, 0, -1.62, cameraZ, 0, 0, 0, false);
            assertEquals(cameraZ >= -.452f, frame.boxInFront(0, 0, 0));
            Vector3f start = new Vector3f(frame.tracerStart).mulPosition(frame.modelView);
            end.zero().mulPosition(frame.modelView);
            assertTrue(BlockEspClip.line(start, end, frame.nearPlane));
            assertTrue(end.z <= -NEAR);
        }
    }
}
