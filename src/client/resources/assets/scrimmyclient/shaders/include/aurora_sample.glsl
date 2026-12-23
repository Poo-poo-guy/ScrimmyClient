#moj_import <scrimmyclient:aurora.glsl>

const float AuroraTau = 6.28318530718;

float auroraHash(vec2 p) {
    vec3 n = fract(vec3(p.xyx) * 0.1031);
    n += dot(n, n.yzx + 33.33);
    return fract((n.x + n.y) * n.z);
}

float auroraNoise(vec2 p, float period) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(auroraHash(vec2(mod(i.x, period), i.y)),
                   auroraHash(vec2(mod(i.x + 1.0, period), i.y)), f.x),
               mix(auroraHash(vec2(mod(i.x, period), i.y + 1.0)),
                   auroraHash(vec2(mod(i.x + 1.0, period), i.y + 1.0)), f.x), f.y);
}

vec3 auroraCurtain(float azimuth, float elevation, float layer) {
    float drift = AuroraTime.x * (0.055 + layer * 0.023);
    float a = azimuth + drift + layer * 0.66;
    float lower = 0.105 + 0.106 * layer + 0.078 * sin(2.0 * a + 0.4)
                + 0.046 * sin(5.0 * a - 0.45 * drift) + 0.020 * cos(9.0 * a);
    float height = mix(0.24, 0.91, AuroraShape.x) * (0.76 + 0.24 * sin(3.0 * a + 0.8));
    float y = (elevation - lower) / height;
    if (y < -0.22 || y > 1.05) return vec3(0.0);

    // Curl the sheet in azimuth, then stretch the same noise several times farther vertically.
    float fold = sin(6.0 * a + 2.1 * y + 0.55 * sin(3.0 * a - 0.3 * drift));
    float ribbon = (a + 0.055 * fold + 0.025 * sin(14.0 * a - 1.25 * y)) / AuroraTau;
    float broad = auroraNoise(vec2(ribbon * 17.0, 0.93 * y + layer * 3.2), 17.0);
    float detail = auroraNoise(vec2(ribbon * 112.0, y * 1.22 - drift * 0.15), 112.0);
    if (AuroraShape.z >= 1.0) {
        detail = 0.73 * detail + 0.27 * auroraNoise(vec2(ribbon * 239.0, y * 2.4 - drift * 0.42), 239.0);
    }
    if (AuroraShape.z >= 2.0) {
        detail = 0.89 * detail + 0.11 * auroraNoise(vec2(ribbon * 409.0, y * 4.1 + drift * 0.32), 409.0);
    }
    float pleats = mix(0.72, 0.28 + 1.70 * detail * detail, AuroraShape.y);
    float edge = exp2(-abs(y - 0.019) * 29.0);
    float sheet = smoothstep(-0.15, 0.025, y) * pow(1.0 - smoothstep(0.06, 1.02, y), 2.1);
    float dissolve = 0.22 + 0.78 * smoothstep(0.18, 0.78, broad);
    float arc = 0.14 + 0.86 * smoothstep(-0.86, 0.35, cos(azimuth + 0.67 * layer));
    float shimmer = 0.90 + 0.10 * sin(23.0 * y + 5.0 * fold - 1.15 * AuroraTime.x);
    vec3 color = mix(AuroraBase.rgb * AuroraBase.a, AuroraAccent.rgb * AuroraAccent.a,
                     smoothstep(0.01, 0.49, y));
    if (AuroraShape.w > 0.5) {
        color = 0.62 + 0.38 * cos(AuroraTau * (vec3(0.0, 0.67, 0.33)
                + ribbon * 2.0 + 0.19 * y + 0.08 * layer));
    }
    return color * arc * dissolve * shimmer * (0.47 * sheet * pleats + 0.24 * edge * (0.42 + 0.58 * detail));
}

vec3 auroraStarlight(vec3 direction) {
    if (AuroraStars.x <= 0.0) return vec3(0.0);
    vec2 p = direction.xz / (abs(direction.x) + abs(direction.y) + abs(direction.z)) * 186.0;
    vec2 cell = floor(p);
    float seed = auroraHash(cell);
    if (seed >= AuroraStars.x * 0.36) return vec3(0.0);
    float light = auroraHash(cell + 48.0);
    vec2 center = 0.25 + 0.5 * vec2(auroraHash(cell + 11.0), auroraHash(cell - 37.0));
    float distanceToStar = length(fract(p) - center);
    float size = mix(0.025, 0.104, pow(light, 5.0));
    float aa = clamp(AuroraOptics.z * 101.0, 0.025, 0.14);
    float core = 1.0 - smoothstep(max(0.0, size - aa), size + aa, distanceToStar);
    float glow = (1.0 - smoothstep(size, 0.24, distanceToStar)) * pow(light, 6.0);
    vec3 tint = mix(vec3(0.71, 0.79, 1.0), vec3(1.0, 0.84, 0.71), auroraHash(cell + 91.0));
    return tint * (0.03 + 0.10 * light) * (core * min(1.0, size / aa) + 0.38 * glow)
         * (0.82 + 0.18 * sin(AuroraTime.y * (0.64 + 0.77 * light) + seed * 23.0));
}

vec3 auroraMeteor(float azimuth, float elevation) {
    if (AuroraStars.y <= 0.0) return vec3(0.0);
    float sequence = AuroraTime.y * AuroraStars.y / 60.0 + 0.86;
    float id = floor(sequence);
    float age = fract(sequence) * 60.0 / AuroraStars.y;
    if (age > 1.7) return vec3(0.0);
    vec2 seed = vec2(id, 17.4);
    float start = AuroraTau * auroraHash(seed);
    float side = auroraHash(seed + 12.0) > 0.5 ? 1.0 : -1.0;
    float headAzimuth = start + side * age * 0.34;
    float headElevation = mix(0.56, 1.17, auroraHash(seed + 44.0)) - 0.22 * age;
    float dx = mod(azimuth - headAzimuth + 3.14159265, AuroraTau) - 3.14159265;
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

// A world-space sky contribution shared by the sky pass and reflected SSR miss rays.
vec3 sampleAuroraColor(vec3 direction) {
    if (direction.y <= 0.0) return vec3(0.0);
    float azimuth = atan(direction.x, direction.z);
    float elevation = asin(clamp(direction.y, 0.0, 1.0));
    float skyFade = smoothstep(0.005, 0.145, elevation);
    vec3 curtain = vec3(0.0);
    if (AuroraTime.w > 0.0 && elevation < 1.54) {
        curtain = auroraCurtain(azimuth, elevation, 0.0) + 0.66 * auroraCurtain(azimuth, elevation, 1.0);
        if (AuroraShape.z >= 1.0) curtain += 0.55 * auroraCurtain(azimuth, elevation, 2.0);
        if (AuroraShape.z >= 2.0) curtain += 0.34 * auroraCurtain(azimuth, elevation, 3.0);
    }
    float zenithFade = 1.0 - smoothstep(0.96, 1.54, elevation);
    curtain = 0.8 * (1.0 - exp(-curtain * AuroraTime.w * 2.2 * zenithFade));
    return (curtain + auroraStarlight(direction) + auroraMeteor(azimuth, elevation)) * skyFade * AuroraTime.z;
}
