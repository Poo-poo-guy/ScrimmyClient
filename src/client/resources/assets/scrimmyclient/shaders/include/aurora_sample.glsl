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

vec3 sampleAuroraCurtains(vec3 direction) {
    if (direction.y <= 0.0 || AuroraTime.w <= 0.0) return vec3(0.0);
    float elevation = asin(clamp(direction.y, 0.0, 1.0));
    if (elevation >= 1.54) return vec3(0.0);
    float azimuth = atan(direction.x, direction.z);
    vec3 curtain = auroraCurtain(azimuth, elevation, 0.0) + 0.66 * auroraCurtain(azimuth, elevation, 1.0);
    if (AuroraShape.z >= 1.0) curtain += 0.55 * auroraCurtain(azimuth, elevation, 2.0);
    if (AuroraShape.z >= 2.0) curtain += 0.34 * auroraCurtain(azimuth, elevation, 3.0);
    float zenithFade = 1.0 - smoothstep(0.96, 1.54, elevation);
    return 0.8 * (1.0 - exp(-curtain * AuroraTime.w * 2.2 * zenithFade))
         * smoothstep(0.005, 0.145, elevation);
}

#ifdef REFLECT_CUSTOM_SKY
#moj_import <scrimmyclient:sky_stars.glsl>
#moj_import <scrimmyclient:horizon.glsl>

// Use the same directional shaders as the sky passes. The analytic planet stays in the sky pass.
vec3 sampleCustomSkyColor(vec3 direction) {
    return sampleHorizonGlow(direction) + sampleAuroraCurtains(direction) + sampleSkyStars(direction);
}
#endif
