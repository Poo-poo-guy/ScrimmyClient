#version 330

#moj_import <scrimmyclient:reflections.glsl>

uniform sampler2D Reflection;

in vec2 screenUv;
out vec4 fragColor;

float hashCell(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float groundNoise(vec2 p, float period) {
    vec2 cell = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hashCell(mod(cell, period));
    float b = hashCell(mod(cell + vec2(1, 0), period));
    float c = hashCell(mod(cell + vec2(0, 1), period));
    float d = hashCell(mod(cell + 1.0, period));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

const float Tau = 6.28318530718;

// One expanding wave train: several thin crests trailing the front, as on still water.
// Returns the surface slope in xy and the crest brightness in z. Waves finer than a pixel
// are faded out, so distant rings disappear instead of turning into speckles.
vec3 waveTrain(vec2 delta, float front, float wavelength, float tail, vec2 pixelX, vec2 pixelY) {
    float d = length(delta);
    float x = d - front;
    if (x > wavelength || x < -tail || d < 0.001) return vec3(0.0);
    vec2 outward = delta / d;
    float footprint = abs(dot(outward, pixelX)) + abs(dot(outward, pixelY));
    float envelope = (1.0 - smoothstep(0.0, wavelength, x)) * smoothstep(-tail, -tail * 0.25, x)
            * smoothstep(0.03, 0.12, d) * (1.0 - smoothstep(0.35, 0.85, footprint / wavelength));
    float wave = x / wavelength * Tau;
    return vec3(outward * cos(wave), pow(max(0.0, sin(wave)), 4.0)) * envelope;
}

// Rain drops scattered over two block cells. Each cycle lands somewhere new, and
// neighboring cells are checked so a ring is never cut off at a cell border.
vec3 rainRings(vec2 ground, vec2 pixelX, vec2 pixelY) {
    float seconds = CameraTime.w * 80.0;
    float density = mix(0.55, 0.9, Weather.x);
    vec3 rings = vec3(0.0);
    for (int layer = 0; layer < 2; ++layer) {
        vec2 p = ground * 0.5 + float(layer) * 0.5;
        for (int y = -1; y <= 1; ++y) {
            for (int x = -1; x <= 1; ++x) {
                vec2 cell = floor(p) + vec2(x, y);
                // A ring reaches at most 0.56 of a cell past its own cell, so most neighbors are skipped.
                vec2 gap = max(max(cell - p, p - cell - 1.0), 0.0);
                if (dot(gap, gap) > 0.32) continue;
                vec2 id = mod(cell, 2048.0) + float(layer) * 37.0;
                float time = seconds * 0.6 + hashCell(id + 11.0);
                vec2 drop = id + mod(floor(time), 48.0) * vec2(17.0, 29.0);
                if (hashCell(drop) > density) continue;
                float age = fract(time);
                vec2 center = cell + vec2(hashCell(drop + 3.0), hashCell(drop + 7.0));
                float reach = 0.45 + 0.55 * hashCell(drop + 5.0);
                float fade = smoothstep(0.0, 0.06, age) * pow(1.0 - age, 1.6);
                rings += waveTrain((p - center) * 2.0, age * reach, 0.12, 0.38, pixelX, pixelY) * fade * 1.6;
            }
        }
    }
    return rings;
}

// Wide, many crested ripples that spread from the player's steps and landings.
vec3 stepRings(vec3 world, vec2 pixelX, vec2 pixelY) {
    vec3 rings = vec3(0.0);
    for (int i = 0; i < 4; ++i) {
        vec4 drop = Drops[i];
        if (drop.w < 0.0 || abs(mod(world.y - drop.y + 2048.0, 4096.0) - 2048.0) > 0.3) continue;
        vec2 delta = mod(world.xz - drop.xz + 2048.0, 4096.0) - 2048.0;
        float fade = pow(max(0.0, 1.0 - drop.w / 1.8), 1.5) * smoothstep(0.0, 0.08, drop.w);
        rings += waveTrain(delta, 0.25 + drop.w * 2.4, 0.19, 1.3, pixelX, pixelY) * fade * 0.7;
    }
    return rings;
}

void main() {
    vec4 base = texture(SceneColor, screenUv);
    fragColor = base;
    ivec2 size = textureSize(SceneDepth, 0);
    ivec2 pixel = ivec2(screenUv * vec2(size));
    float depth = texelFetch(SceneDepth, pixel, 0).r;
    if (depth >= SkyDepth) return;
    vec3 point = viewPosition((vec2(pixel) + 0.5) / vec2(size), depth);
    float distanceToEye = length(point);
    float fade = 1.0 - smoothstep(Trace.x * 0.7, Trace.x, distanceToEye);
    if (fade <= 0.0 || !facesUp(pixel, size, point)) return;

    vec3 world = transpose(mat3(View)) * point + CameraTime.xyz;
    vec3 rings = vec3(0.0);
    if (Trace.w > 0.5) {
        vec2 pixelX = dFdx(world.xz), pixelY = dFdy(world.xz);
        if (distanceToEye < 48.0) {
            rings = rainRings(world.xz, pixelX, pixelY) + stepRings(world, pixelX, pixelY);
            rings *= 1.0 - smoothstep(24.0, 48.0, distanceToEye);
        }
    }
    vec2 slope = rings.xy;
    vec3 bend = mat3(View) * vec3(slope.x, 0.0, slope.y);
    vec2 uv = screenUv + bend.xy * 0.035 / (1.0 + distanceToEye * 0.12);
    vec4 layer = texture(Reflection, clamp(uv, vec2(0.001), vec2(0.999)));
    if (layer.a <= 0.0) return;

    float patchNoise = 0.72 * groundNoise(world.xz * 0.25, 1024.0) + 0.28 * groundNoise(world.xz, 4096.0);
    float gloss = 1.0 - Material.y * 0.7 * (1.0 - smoothstep(0.38, 0.66, patchNoise));
    float cosTheta = clamp(dot(-point / distanceToEye, mat3(View) * vec3(0.0, 1.0, 0.0)), 0.0, 1.0);
    float grazing = pow(1.0 - cosTheta, 3.0);
    float amount = Material.x * fade;
    // Far ground stays dark and glossy instead of turning into a flat sheet of horizon color.
    float distant = smoothstep(8.0, 64.0, distanceToEye);
    // Short rays hit something close by, such as a mob. Show it solid, not see-through.
    float solid = 1.0 - smoothstep(0.2, 0.6, layer.a);
    float mirror = amount * mix(gloss * mix(0.55, 0.96, grazing) * (1.0 - 0.3 * distant), 0.85, solid);
    // A thin bright edge where the ground meets the horizon glow.
    mirror = mix(mirror, amount * 0.9, 1.0 - smoothstep(0.0, 0.04, cosTheta));

    // Darken the block but keep its texture, then lay the reflection over it.
    vec3 wet = base.rgb * (1.0 - Material.w * 0.8 * amount) * (1.0 - mirror * mix(0.45, 0.9, solid)) * (1.0 - distant * 0.1 * amount);
    // Each crest has a lit and a shaded side, measured along the view so it follows the camera.
    vec2 away = world.xz - CameraTime.xz;
    float shade = dot(slope, away / max(length(away), 0.001));
    vec3 reflected = layer.rgb * clamp(1.0 + shade * 0.55, 0.45, 1.6);
    // Crests also catch the horizon light, so rings show over a dark patch of sky.
    vec4 level = Projection * vec4(mat3(View) * normalize((transpose(mat3(View)) * point) * vec3(1.0, 0.0, 1.0)
            + vec3(1e-5, 0.0, 0.0)), 0.0);
    float horizonY = level.w > 0.0 ? level.y / level.w * 0.5 + 0.5 : 0.5;
    vec3 light = texture(Reflection, vec2(uv.x, clamp(horizonY - 0.05, 0.001, 0.999))).rgb;
    vec3 color = wet * (1.0 + shade * 0.2) + reflected * mirror + light * rings.z * 0.32 * amount;
    // Break up banding in the dark gradients.
    color += (hashCell(gl_FragCoord.xy) - 0.5) / 255.0;
    fragColor = vec4(clamp(color, 0.0, 1.0), base.a);
}
