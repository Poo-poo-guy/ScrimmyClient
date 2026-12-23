#version 330

#moj_import <scrimmyclient:reflections.glsl>

#ifdef REFLECT_CUSTOM_SKY
#moj_import <scrimmyclient:aurora_sample.glsl>
#endif

in vec2 screenUv;
out vec4 fragColor;

const float Tau = 6.28318530718;
const vec2 BlurDirections[8] = vec2[](
    vec2(1, 0), vec2(-1, 0), vec2(0, 1), vec2(0, -1),
    vec2(0.707, 0.707), vec2(-0.707, -0.707), vec2(-0.707, 0.707), vec2(0.707, -0.707)
);

float screenEdge(vec2 uv) {
    vec2 edge = min(uv, 1.0 - uv);
    return min(edge.x, edge.y);
}

vec3 neighborDelta(ivec2 pixel, vec3 point, ivec2 size) {
    ivec2 clamped = clamp(pixel, ivec2(0), size - 1);
    float depth = texelFetch(SceneDepth, clamped, 0).r;
    if (depth >= SkyDepth || any(notEqual(clamped, pixel))) return vec3(1e8);
    return viewPosition((vec2(clamped) + 0.5) / vec2(size), depth) - point;
}

vec3 faceNormal(ivec2 pixel, ivec2 size, vec3 point) {
    // At depth discontinuities choose the nearer neighbor on each axis before snapping in world space.
    vec3 left = neighborDelta(pixel - ivec2(1, 0), point, size);
    vec3 right = neighborDelta(pixel + ivec2(1, 0), point, size);
    vec3 down = neighborDelta(pixel - ivec2(0, 1), point, size);
    vec3 up = neighborDelta(pixel + ivec2(0, 1), point, size);
    vec3 dx = dot(left, left) < dot(right, right) ? -left : right;
    vec3 dy = dot(down, down) < dot(up, up) ? -down : up;
    float maxSpan = max(0.16, length(point) * 0.045);
    if (dot(dx, dx) > maxSpan * maxSpan || dot(dy, dy) > maxSpan * maxSpan) return vec3(0.0);
    vec3 crossProduct = cross(dx, dy);
    if (dot(crossProduct, crossProduct) < 1e-14) return vec3(0.0);
    vec3 normal = normalize(transpose(mat3(View)) * crossProduct);
    vec3 axes = abs(normal);
    if (axes.y >= max(axes.x, axes.z)) return vec3(0.0, sign(normal.y), 0.0);
    if (axes.x >= axes.z) return vec3(sign(normal.x), 0.0, 0.0);
    return vec3(0.0, 0.0, sign(normal.z));
}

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

vec2 rippleSlope(vec2 world) {
    float waveA = Tau * fract(dot(world, vec2(3.0, 5.0) / 8.0) - 53.0 * CameraTime.w);
    float waveB = Tau * fract(dot(world, vec2(7.0, -2.0) / 8.0) + 71.0 * CameraTime.w);
    return vec2(cos(waveA) + 0.5 * cos(waveB), sin(waveB) - 0.5 * sin(waveA));
}

bool projectRay(vec3 point, out vec2 uv) {
    vec4 clip = Projection * vec4(point, 1.0);
    if (clip.w <= 0.0) return false;
    uv = clip.xy / clip.w * 0.5 + 0.5;
    return screenEdge(uv) > 0.0;
}

float depthGap(vec2 uv, vec3 rayPoint) {
    float depth = texture(SceneDepth, uv).r;
    if (depth >= SkyDepth) return -1e4;
    return viewPosition(uv, depth).z - rayPoint.z;
}

vec3 filteredHit(vec2 uv, float travel) {
    vec3 color = texture(SceneColor, uv).rgb;
    float radius = Material.z * smoothstep(0.0, Trace.x * 0.75, travel);
    if (radius < 0.01) return color;
    vec2 stride = (0.6 + 8.0 * radius) / vec2(textureSize(SceneColor, 0));
    vec3 sum = color * 2.0;
    float weights = 2.0;
    for (int i = 0; i < int(Trace.z) - 1; ++i) {
        vec2 tap = uv + BlurDirections[i] * stride;
        if (screenEdge(tap) <= 0.0) continue;
        sum += texture(SceneColor, tap).rgb;
        weights += 1.0;
    }
    return sum / weights;
}

vec4 raymarch(vec3 origin, vec3 dir, float distanceLimit) {
    float previous = 0.0;
    float previousGap = -1.0;
    // Quadratic strides resolve nearby geometry first. Refine the first visible depth crossing.
    for (int i = 1; i <= int(Trace.y); ++i) {
        float stepFraction = float(i) / Trace.y;
        float travel = 0.1 + (distanceLimit - 0.1) * stepFraction * stepFraction;
        vec3 samplePoint = origin + dir * travel;
        vec2 uv;
        if (!projectRay(samplePoint, uv)) break;
        float gap = depthGap(uv, samplePoint);
        if (gap >= 0.0 && previousGap < 0.0) {
            float low = previous;
            float high = travel;
            for (int j = 0; j < 5; ++j) {
                float mid = (low + high) * 0.5;
                vec3 midPoint = origin + dir * mid;
                vec2 midUv;
                if (projectRay(midPoint, midUv) && depthGap(midUv, midPoint) >= 0.0) high = mid;
                else low = mid;
            }
            vec3 hit = origin + dir * high;
            vec2 hitUv;
            if (projectRay(hit, hitUv)) {
                float hitGap = depthGap(hitUv, hit);
                float thickness = clamp(0.075 + abs(hit.z) * 0.004, 0.075, 0.28);
                if (hitGap >= 0.0 && hitGap <= thickness && high >= 0.16) {
                    float confidence = smoothstep(0.0, 0.105, screenEdge(hitUv))
                            * (1.0 - smoothstep(distanceLimit * 0.64, distanceLimit, high))
                            * (1.0 - smoothstep(thickness * 0.5, thickness, hitGap));
                    return vec4(filteredHit(hitUv, high), confidence);
                }
            }
        }
        previous = travel;
        previousGap = gap;
    }
    return vec4(0.0);
}

void main() {
    fragColor = vec4(0.0);
    ivec2 size = textureSize(SceneDepth, 0);
    ivec2 pixel = ivec2(screenUv * vec2(size));
    float depth = texelFetch(SceneDepth, pixel, 0).r;
    if (depth >= SkyDepth) return;
    vec2 uv = (vec2(pixel) + 0.5) / vec2(size);
    vec3 point = viewPosition(uv, depth);
    float distanceToEye = length(point);
    if (distanceToEye >= Trace.x || distanceToEye < 0.04) return;

    vec3 axis = faceNormal(pixel, size, point);
    float face = axis.y > 0.0 ? 1.0 : abs(axis.x) + abs(axis.z) > 0.0 ? Trace.w : 0.0;
    if (face <= 0.0) return;
    vec3 world = transpose(mat3(View)) * point + CameraTime.xyz;
    vec2 ground = axis.x != 0.0 ? world.zy : axis.z != 0.0 ? world.xy : world.xz;
    float patch = 0.72 * groundNoise(ground * 0.25, 1024.0) + 0.28 * groundNoise(ground, 4096.0);
    float wet = smoothstep(1.0 - Material.y - 0.16, 1.0 - Material.y + 0.16, patch);
    if (wet <= 0.004) return;

    vec3 normal = mat3(View) * axis;
    vec3 incident = point / distanceToEye;
    float cosTheta = clamp(dot(-incident, normal), 0.0, 1.0);
    if (cosTheta <= 0.008) return;
    if (Weather.y > 0.5 && axis.y > 0.0) {
        vec2 ripple = rippleSlope(ground) * wet * mix(0.0025, 0.018, Weather.x);
        normal = normalize(mat3(View) * vec3(ripple.x, 1.0, ripple.y));
    }
    vec3 dir = reflect(incident, normal);
    float sourceFade = 1.0 - smoothstep(Trace.x * 0.63, Trace.x, distanceToEye);
    float distanceLimit = Trace.x * mix(0.75, 1.0, sourceFade);
    vec4 hit = raymarch(point + mat3(View) * axis * 0.045, dir, distanceLimit);

    float skyLuma = dot(Sky.rgb, vec3(0.2126, 0.7152, 0.0722));
    vec3 fallback = Sky.w > 0.5 ? vec3(0.0) : mix(vec3(skyLuma), Sky.rgb, Weather.z);
    float skyConfidence = hit.a;
#ifdef REFLECT_CUSTOM_SKY
    if (hit.a < 1.0) {
        vec3 customSky = sampleCustomSkyColor(normalize(transpose(mat3(View)) * dir));
        fallback = min(customSky, vec3(1.0));
        skyConfidence = max(skyConfidence, min(0.90, 4.0 * max(customSky.r, max(customSky.g, customSky.b))));
    }
#endif
    vec3 reflected = mix(fallback, hit.rgb, hit.a);
    reflected = mix(reflected, reflected * (0.84 + 0.32 * Sky.rgb), Weather.z * 0.20 * (1.0 - Sky.w));
    // Schlick Fresnel keeps the clear coat subtle head-on and builds it toward grazing angles.
    float fresnel = 0.045 + 0.955 * pow(1.0 - cosTheta, 5.0);
    float gloss = mix(0.30, fresnel, Material.w);
    float opacity = Material.x * face * wet * sourceFade * (0.055 + 0.78 * gloss);
    opacity *= mix(0.37, 1.0, skyConfidence) * mix(0.55, 1.0, smoothstep(0.0, 0.055, screenEdge(uv)));
    fragColor = vec4(reflected, min(opacity, 0.62));
}
