#version 330

#moj_import <scrimmyclient:reflections.glsl>

#ifdef REFLECT_CUSTOM_SKY
#moj_import <scrimmyclient:aurora_sample.glsl>
#endif

in vec2 screenUv;
out vec4 fragColor;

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

// What the ray sees when it hits no terrain. CustomSky is sampled directly, so it also
// reflects when the sky is off screen. On screen sky pixels add the planet and shooting stars.
vec3 skyColor(vec3 dir) {
    vec3 color = Sky.w > 0.5 ? vec3(0.0) : Sky.rgb;
#ifdef REFLECT_CUSTOM_SKY
    color = min(sampleCustomSkyColor(normalize(transpose(mat3(View)) * dir)), vec3(1.0));
#endif
    vec4 far = Projection * vec4(dir, 0.0);
    if (far.w > 0.0) {
        vec2 uv = far.xy / far.w * 0.5 + 0.5;
        if (screenEdge(uv) > 0.0 && texture(SceneDepth, uv).r >= SkyDepth) {
            color = mix(color, texture(SceneColor, uv).rgb, smoothstep(0.0, 0.12, screenEdge(uv)));
        }
    }
    return color;
}

// Returns the hit color, confidence, and the distance the ray travelled.
vec4 raymarch(vec3 origin, vec3 dir, float limit, out float travelled) {
    float previous = 0.0;
    float previousGap = -1.0;
    travelled = limit;
    for (int i = 1; i <= int(Trace.y); ++i) {
        float stepFraction = float(i) / Trace.y;
        float travel = 0.1 + (limit - 0.1) * stepFraction * stepFraction;
        vec3 samplePoint = origin + dir * travel;
        vec2 uv;
        if (!projectRay(samplePoint, uv)) break;
        float gap = depthGap(uv, samplePoint);
        if (gap >= 0.0 && previousGap < 0.0) {
            float low = previous;
            float high = travel;
            for (int j = 0; j < 6; ++j) {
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
                float thickness = max(0.45 + abs(hit.z) * 0.012, min((travel - previous) * 0.2, 1.0));
                if (hitGap >= 0.0 && hitGap <= thickness && high >= 0.16) {
                    travelled = high;
                    float confidence = smoothstep(0.0, 0.08, screenEdge(hitUv))
                            * (1.0 - smoothstep(limit * 0.7, limit, high));
                    return vec4(texture(SceneColor, hitUv).rgb, confidence);
                }
            }
        }
        previous = travel;
        previousGap = gap;
    }
    return vec4(0.0);
}

// Alpha 0 marks pixels without a reflection. Otherwise it is how far the ray went,
// so that the blur keeps contact reflections sharp and softens distant ones.
void main() {
    fragColor = vec4(0.0);
    ivec2 size = textureSize(SceneDepth, 0);
    ivec2 pixel = ivec2(screenUv * vec2(size));
    float depth = texelFetch(SceneDepth, pixel, 0).r;
    if (depth >= SkyDepth) return;
    vec3 point = viewPosition((vec2(pixel) + 0.5) / vec2(size), depth);
    float distanceToEye = length(point);
    if (distanceToEye >= Trace.x || distanceToEye < 0.04 || !facesUp(pixel, size, point)) return;

    vec3 normal = mat3(View) * vec3(0.0, 1.0, 0.0);
    vec3 dir = reflect(point / distanceToEye, normal);
    float travelled;
    float limit = clamp(distanceToEye * 2.0 + 24.0, 32.0, 192.0);
    vec4 hit = raymarch(point + normal * (0.03 + distanceToEye * 0.002), dir, limit, travelled);
    // Only the sky is brightened. Mirrored mobs and blocks keep their true color.
    vec3 reflected = hit.a < 1.0 ? mix(skyColor(dir) * 1.25, hit.rgb, hit.a) : hit.rgb;
    float spread = mix(1.0, clamp(travelled / 24.0, 0.0, 1.0), hit.a);
    fragColor = vec4(reflected, 0.1 + 0.9 * spread);
}
