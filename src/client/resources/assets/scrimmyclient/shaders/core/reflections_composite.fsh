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

// Small concentric rings from drops, one possible drop in each two block cell.
vec2 rainRings(vec2 ground) {
    float seconds = CameraTime.w * 80.0;
    float density = mix(0.55, 0.9, Weather.x);
    vec2 slope = vec2(0.0);
    for (int layer = 0; layer < 2; ++layer) {
        vec2 p = ground * 0.5 + float(layer) * 0.5;
        vec2 cell = mod(floor(p), 2048.0) + float(layer) * 37.0;
        if (hashCell(cell) > density) continue;
        float phase = fract(seconds * 0.8 + hashCell(cell + 11.0));
        vec2 center = floor(p) + 0.3 + 0.4 * vec2(hashCell(cell + 3.0), hashCell(cell + 7.0));
        vec2 delta = (p - center) * 2.0;
        float d = length(delta);
        float x = d - phase * 0.65;
        float fade = (1.0 - phase) * (1.0 - phase);
        slope += delta / max(d, 0.001) * sin(x * 34.0) * exp(-x * x * 80.0) * fade * 1.5;
    }
    return slope;
}

// Larger rings that spread from the player's steps and landings.
vec2 stepRings(vec3 world) {
    vec2 slope = vec2(0.0);
    for (int i = 0; i < 4; ++i) {
        vec4 drop = Drops[i];
        if (drop.w < 0.0 || abs(mod(world.y - drop.y + 2048.0, 4096.0) - 2048.0) > 0.3) continue;
        vec2 delta = mod(world.xz - drop.xz + 2048.0, 4096.0) - 2048.0;
        float d = length(delta);
        float x = d - drop.w * 2.2;
        float fade = max(0.0, 1.0 - drop.w / 1.8);
        slope += delta / max(d, 0.001) * sin(x * 20.0) * exp(-x * x * 3.0) * fade * fade;
    }
    return slope;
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
    vec2 slope = vec2(0.0);
    if (Trace.w > 0.5) {
        float near = 1.0 - smoothstep(14.0, 40.0, distanceToEye);
        if (near > 0.0) slope = (rainRings(world.xz) + stepRings(world) * 0.7) * near;
    }
    vec3 bend = mat3(View) * vec3(slope.x, 0.0, slope.y);
    vec2 uv = screenUv + bend.xy * 0.055 / (1.0 + distanceToEye * 0.12);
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
    float glint = dot(slope, vec2(0.6, 0.8));
    vec3 reflected = layer.rgb * max(0.0, 1.0 + glint * 1.4);
    // Ring crests catch the light of the horizon, so they show even over a dark patch of sky.
    vec4 level = Projection * vec4(mat3(View) * normalize((transpose(mat3(View)) * point) * vec3(1.0, 0.0, 1.0) + vec3(1e-5, 0.0, 0.0)), 0.0);
    float horizonY = level.w > 0.0 ? level.y / level.w * 0.5 + 0.5 : 0.5;
    vec3 light = texture(Reflection, vec2(uv.x, clamp(horizonY - 0.05, 0.001, 0.999))).rgb;
    vec3 color = wet + reflected * mirror + (light + 0.12) * max(0.0, glint) * 0.7 * amount;
    // Break up banding in the dark gradients.
    color += (hashCell(gl_FragCoord.xy) - 0.5) / 255.0;
    fragColor = vec4(clamp(color, 0.0, 1.0), base.a);
}
