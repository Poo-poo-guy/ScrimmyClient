package com.scrimmy.client.render;

import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** Camera-space clipping contract shared with block_esp_clip.glsl (forward is negative Z). */
public final class BlockEspClip {
    private BlockEspClip() {}

    public static float nearPlane(Matrix4fc projection) {
        return projection.m32() / (projection.m22() - 1);
    }

    public static boolean boxInFront(Matrix4fc modelView, float x, float y, float z, float near) {
        float depth = -(modelView.m02()*x + modelView.m12()*y + modelView.m22()*z + modelView.m32());
        float radius = .502f * (Math.abs(modelView.m02()) + Math.abs(modelView.m12()) + Math.abs(modelView.m22()));
        return depth + radius >= near;
    }

    /** Allocation-free reference for the GPU ribbon clipping math; mutates caller scratch. */
    public static boolean line(Vector3f a, Vector3f b, float near) {
        if (a.z > -near && b.z > -near) return false;
        if (a.z > -near) {
            float t = (-near - a.z) / (b.z - a.z);
            a.lerp(b, t); a.z = -near;
        } else if (b.z > -near) {
            float t = (-near - b.z) / (a.z - b.z);
            b.lerp(a, t); b.z = -near;
        }
        return true;
    }
}
