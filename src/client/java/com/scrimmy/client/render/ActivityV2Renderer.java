package com.scrimmy.client.render;

import com.scrimmy.client.module.basefinding.ActivityV2;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Map;

/** A glowing search circle and light beam for each place ActivityV2 suspects. */
public final class ActivityV2Renderer implements AutoCloseable {
    private static final int SEGMENTS = 128, BEAM_STEPS = 24;
    private static final float[] COS = new float[SEGMENTS + 1], SIN = new float[SEGMENTS + 1];
    static {
        for (int i = 0; i <= SEGMENTS; i++) {
            COS[i] = (float) Math.cos(i * Math.PI * 2 / SEGMENTS);
            SIN[i] = (float) Math.sin(i * Math.PI * 2 / SEGMENTS);
        }
    }

    private static final class Visual {
        double x, y, z, radius, age, alpha;
        boolean wanted;
    }

    private final ActivityV2 module;
    private final WorldOverlayRenderer geometry = new WorldOverlayRenderer("Scrimmy ActivityV2");
    private final Matrix4f view = new Matrix4f();
    private final Map<Integer, Visual> visuals = new HashMap<>();
    private long lastFrame;

    public ActivityV2Renderer(ActivityV2 module) {
        this.module = module;
    }

    public void initialize() {
        geometry.reserve(16 * 6000);
    }

    public void clear() {
        visuals.clear();
        geometry.clear();
        lastFrame = 0;
    }

    public void extract(WorldExtractionContext context) {
        geometry.clear();
        Minecraft client = Minecraft.getInstance();
        if (!module.enabled() || client.level == null || client.level != module.world()) return;
        long now = System.nanoTime();
        double dt = lastFrame == 0 ? 0 : Math.min(.1, (now - lastFrame) / 1e9);
        lastFrame = now;
        double blend = -Math.expm1(-6 * dt);

        for (Visual visual : visuals.values()) visual.wanted = false;
        for (var site : module.tracker.sites()) {
            if (site.count() < module.minMobs.get()) continue;
            Visual v = visuals.get(site.key);
            double radius = site.radius(module.reach.get());
            if (v == null) {
                visuals.put(site.key, v = new Visual());
                v.x = site.x();
                v.y = site.y();
                v.z = site.z();
                v.radius = radius;
            }
            v.wanted = true;
            v.x += (site.x() - v.x) * blend;
            v.y += (site.y() - v.y) * blend;
            v.z += (site.z() - v.z) * blend;
            v.radius += (radius - v.radius) * blend;
        }

        view.set(context.viewMatrix());
        geometry.begin(view);
        var camera = context.worldState().cameraRenderState.pos;
        double time = now / 1e9;
        var iterator = visuals.values().iterator();
        while (iterator.hasNext()) {
            Visual v = iterator.next();
            v.age += dt;
            v.alpha += ((v.wanted ? 1 : 0) - v.alpha) * -Math.expm1(-4 * dt);
            if (!v.wanted && v.alpha < .01) {
                iterator.remove();
                continue;
            }
            float x = (float) (v.x - camera.x), y = (float) (v.y - camera.y), z = (float) (v.z - camera.z);
            // Ease out: the circle sweeps outward quickly, then settles.
            double grow = 1 - Math.pow(1 - Math.min(1, v.age / 1.1), 3);
            circle(x, y, z, (float) (v.radius * grow), v.alpha, time);
            beam(x, y, z, v.alpha, time, grow);
        }
    }

    private void circle(float x, float y, float z, float radius, double alpha, double time) {
        int color = module.color.get();
        int bright = mix(color, 0xffffffff, .45);
        double breathe = .85 + .15 * Math.sin(time * 2);
        // Soft floor that thickens toward the rim.
        band(x, y, z, radius * .55f, 0, radius, 0, fade(color, 0), fade(color, alpha * .16 * breathe));
        // Light wall rising from the rim.
        band(x, y, z, radius, 0, radius, 14, fade(color, alpha * .34 * breathe), fade(color, 0));
        band(x, y, z, radius, 0, radius, 3, fade(bright, alpha * .4), fade(color, 0));
        ring(x, y, z, radius, fade(color, alpha * .22), 11, 1, 0);
        ring(x, y, z, radius, fade(bright, alpha), 2.5f, 1, 0);
        // Two sets of broken arcs turning against each other.
        ring(x, y + .4f, z, radius * 1.045f, fade(bright, alpha * .75), 2, 2, time * .22);
        ring(x, y + .4f, z, radius * .93f, fade(color, alpha * .55), 1.5f, 4, -time * .34);
        for (int i = 0; i < 2; i++) {
            double wave = (time * .35 + i * .5) % 1;
            ring(x, y + .2f, z, (float) (radius * wave), fade(color, alpha * .7 * (1 - wave) * Math.min(1, wave * 5)),
                    2, 1, 0);
        }
    }

    /** A flat or upright ring of quads blending from the inner color to the outer one. */
    private void band(float x, float y, float z, float fromRadius, float fromHeight, float toRadius,
                      float toHeight, int fromColor, int toColor) {
        for (int i = 0; i < SEGMENTS; i++) {
            float ax = COS[i], az = SIN[i], bx = COS[i + 1], bz = SIN[i + 1];
            point(x + ax * fromRadius, y + fromHeight, z + az * fromRadius, fromColor);
            point(x + bx * fromRadius, y + fromHeight, z + bz * fromRadius, fromColor);
            point(x + bx * toRadius, y + toHeight, z + bz * toRadius, toColor);
            point(x + ax * toRadius, y + toHeight, z + az * toRadius, toColor);
        }
    }

    /** Arcs above one split the ring into that many dashes-and-gaps. */
    private void ring(float x, float y, float z, float radius, int color, float width, int arcs, double turn) {
        if (color >>> 24 == 0) return;
        float cos = (float) Math.cos(turn), sin = (float) Math.sin(turn);
        for (int i = 0; i < SEGMENTS; i++) {
            if (arcs > 1 && i * arcs * 2 / SEGMENTS % 2 == 1) continue;
            float ax = COS[i] * cos - SIN[i] * sin, az = COS[i] * sin + SIN[i] * cos;
            float bx = COS[i + 1] * cos - SIN[i + 1] * sin, bz = COS[i + 1] * sin + SIN[i + 1] * cos;
            geometry.line(x + ax * radius, y, z + az * radius, x + bx * radius, y, z + bz * radius, color, width);
        }
    }

    private void beam(float x, float y, float z, double alpha, double time, double grow) {
        int color = module.color.get();
        int bright = mix(color, 0xffffffff, .7);
        double distance = Math.hypot(x, z);
        // Widen with distance so it still reads from far away.
        float scale = (float) Math.max(1, distance / 130);
        float bottom = y - 8, height = (float) (300 * grow);
        // Sideways direction that keeps the flat glow facing the camera.
        float sx = distance < .01 ? 1 : (float) (-z / distance), sz = distance < .01 ? 0 : (float) (x / distance);
        double near = Math.clamp(distance / 12, .25, 1);
        double pulse = .9 + .1 * Math.sin(time * 3.1);
        glow(x, bottom, z, sx, sz, 13 * scale, height, fade(color, alpha * .34 * pulse * near));
        glow(x, bottom, z, sx, sz, 4.5f * scale, height, fade(color, alpha * .72 * near));
        glow(x, bottom, z, sx, sz, 1.4f * scale, height, fade(bright, alpha * near));

        // Two strands of light winding up the beam.
        for (int strand = 0; strand < 2; strand++) {
            float px = 0, py = 0, pz = 0;
            for (int i = 0; i <= 96; i++) {
                double t = i / 96.0, angle = t * 22 - time * 2.4 + strand * Math.PI;
                float swirl = (float) (4.6 * scale * (1 - t * .6));
                float nx = x + (float) Math.cos(angle) * swirl, ny = y + (float) t * height * .45f;
                float nz = z + (float) Math.sin(angle) * swirl;
                if (i > 0) geometry.line(px, py, pz, nx, ny, nz, fade(bright, alpha * .7 * (1 - t) * near), 2.2f);
                px = nx;
                py = ny;
                pz = nz;
            }
        }
        for (int i = 0; i < 3; i++) {
            double rise = (time * .22 + i / 3.0) % 1;
            ring(x, y + (float) (rise * 90), z, (float) ((9 - rise * 5) * scale),
                    fade(bright, alpha * (1 - rise) * Math.min(1, rise * 6) * near), 2, 1, 0);
        }
        ring(x, y + .3f, z, 6 * scale, fade(bright, alpha * .9), 2.5f, 1, 0);
        band(x, y + .1f, z, 0, 0, 10 * scale, 0, fade(bright, alpha * .45), fade(color, 0));
    }

    /** One soft column: opaque down the middle, clear at both sides, fading out toward the top. */
    private void glow(float x, float y, float z, float sx, float sz, float width, float height, int color) {
        for (int i = 0; i < BEAM_STEPS; i++) {
            float a = (float) i / BEAM_STEPS, b = (float) (i + 1) / BEAM_STEPS;
            int low = fade(color, Math.pow(1 - a, 1.6)), high = fade(color, Math.pow(1 - b, 1.6));
            for (int side = -1; side <= 1; side += 2) {
                float ex = x + sx * width * side, ez = z + sz * width * side;
                point(x, y + a * height, z, low);
                point(ex, y + a * height, ez, low & 0xffffff);
                point(ex, y + b * height, ez, high & 0xffffff);
                point(x, y + b * height, z, high);
            }
        }
    }

    private void point(float x, float y, float z, int color) {
        geometry.vertex(x, y, z, color, 0, 0, 0, 0, 0);
    }

    private static int fade(int color, double alpha) {
        return (int) ((color >>> 24) * Math.clamp(alpha, 0, 1)) << 24 | (color & 0xffffff);
    }

    private static int mix(int color, int other, double amount) {
        int result = color & 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int a = color >> shift & 255, b = other >> shift & 255;
            result |= (int) (a + (b - a) * amount) << shift;
        }
        return result;
    }

    public void draw(WorldRenderContext context) {
        if (module.enabled()) geometry.draw(context);
    }

    @Override public void close() {
        clear();
        geometry.close();
    }
}
