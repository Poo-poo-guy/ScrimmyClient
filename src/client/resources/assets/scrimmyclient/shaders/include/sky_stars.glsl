#moj_import <scrimmyclient:aurora.glsl>

const float SkyTau = 6.28318530718;

float skyHash(vec2 p) {
    vec3 n = fract(vec3(p.xyx) * 0.1031);
    n += dot(n, n.yzx + 33.33);
    return fract((n.x + n.y) * n.z);
}

vec3 skyStarlight(vec3 direction) {
    if (AuroraStars.x <= 0.0) return vec3(0.0);
    vec2 p = direction.xz / (abs(direction.x) + abs(direction.y) + abs(direction.z)) * 186.0;
    vec2 cell = floor(p);
    float seed = skyHash(cell);
    if (seed >= AuroraStars.x * 0.36) return vec3(0.0);
    float light = skyHash(cell + 48.0);
    vec2 center = 0.25 + 0.5 * vec2(skyHash(cell + 11.0), skyHash(cell - 37.0));
    // Measure against the star on the sphere so grid projection cannot stretch its core into a streak.
    vec2 projectedCenter = (cell + center) / 186.0;
    vec3 starDirection = normalize(vec3(projectedCenter.x,
            max(0.0, 1.0 - abs(projectedCenter.x) - abs(projectedCenter.y)), projectedCenter.y));
    float distanceToStar = length(direction - starDirection);
    float size = mix(0.00025, 0.00088, pow(light, 5.0));
    float aa = clamp(AuroraOptics.z * 0.43, 0.00016, 0.00122);
    float core = 1.0 - smoothstep(max(0.0, size - aa), size + aa, distanceToStar);
    float glow = (1.0 - smoothstep(size, 0.0016, distanceToStar)) * pow(light, 6.0);
    vec3 tint = mix(vec3(0.71, 0.79, 1.0), vec3(1.0, 0.84, 0.71), skyHash(cell + 91.0));
    return tint * (AuroraStars.z * (0.036 + 0.20 * light)) * (core * min(1.0, size / aa) + 0.38 * glow)
         * (0.91 + 0.09 * sin(AuroraTime.y * (0.64 + 0.77 * light) + seed * 23.0));
}

vec3 skyMeteor(float azimuth, float elevation) {
    if (AuroraStars.y <= 0.0) return vec3(0.0);
    float sequence = AuroraTime.y * AuroraStars.y / 60.0 + 0.86;
    float id = floor(sequence);
    float age = fract(sequence) * 60.0 / AuroraStars.y;
    if (age > 1.7) return vec3(0.0);
    vec2 seed = vec2(id, 17.4);
    float start = SkyTau * skyHash(seed);
    float side = skyHash(seed + 12.0) > 0.5 ? 1.0 : -1.0;
    float headAzimuth = start + side * age * 0.34;
    float headElevation = mix(0.56, 1.17, skyHash(seed + 44.0)) - 0.22 * age;
    float dx = mod(azimuth - headAzimuth + 3.14159265, SkyTau) - 3.14159265;
    vec2 delta = vec2(dx * cos(headElevation), elevation - headElevation);
    vec2 axis = normalize(vec2(side * 0.34 * cos(headElevation), -0.22));
    float along = -dot(delta, axis);
    float across = abs(dot(delta, vec2(axis.y, -axis.x)));
    float head = exp2(-length(delta) * 510.0) * 1.15;
    float tail = exp2(-abs(across) * 580.0 - max(0.0, along) * 19.0)
                * smoothstep(-0.012, 0.012, along) * (1.0 - smoothstep(0.06, 0.31, along));
    return vec3(0.71, 0.84, 1.0) * (head + 0.62 * tail) * smoothstep(0.02, 0.14, age)
         * (1.0 - smoothstep(1.1, 1.7, age));
}

vec3 sampleSkyStars(vec3 direction) {
    if (direction.y <= 0.0) return vec3(0.0);
    float fade = smoothstep(0.005, 0.145, direction.y);
    vec3 color = skyStarlight(direction);
    if (AuroraStars.y > 0.0) {
        color += skyMeteor(atan(direction.x, direction.z), asin(clamp(direction.y, 0.0, 1.0)));
    }
    return fade * color;
}
