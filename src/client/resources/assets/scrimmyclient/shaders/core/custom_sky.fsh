#version 330

#moj_import <scrimmyclient:custom_sky.glsl>

in vec3 worldRay;
out vec4 fragColor;

const float INNER_RING = 1.24;
const float OUTER_RING = 2.26;
const float TAU = 6.28318530718;
const float BAYER[16] = float[16](
     0.0,  8.0,  2.0, 10.0,
    12.0,  4.0, 14.0,  6.0,
     3.0, 11.0,  1.0,  9.0,
    15.0,  7.0, 13.0,  5.0
);

float hash(vec2 p) {
    vec3 n = fract(vec3(p.xyx) * 0.1031);
    n += dot(n, n.yzx + 33.33);
    return fract((n.x + n.y) * n.z);
}

// Value noise and its analytic gradient in the same four grid samples.
vec3 noiseGradient(vec2 p) {
    vec2 cell = floor(p);
    vec2 f = fract(p);
    vec2 curve = f * f * (3.0 - 2.0 * f);
    vec2 slope = 6.0 * f * (1.0 - f);
    float a = hash(cell);
    float b = hash(cell + vec2(1.0, 0.0));
    float c = hash(cell + vec2(0.0, 1.0));
    float d = hash(cell + vec2(1.0, 1.0));
    float crossTerm = a - b - c + d;
    return vec3(a + (b - a) * curve.x + (c - a) * curve.y + crossTerm * curve.x * curve.y,
                slope.x * (b - a + crossTerm * curve.y),
                slope.y * (c - a + crossTerm * curve.x));
}

vec3 cloudFbm(vec2 p, bool high, float footprint) {
    vec3 cloud = noiseGradient(p);
    if (high) {
        float mid = 0.34 * (1.0 - smoothstep(0.13, 0.35, footprint));
        float fine = 0.14 * (1.0 - smoothstep(0.06, 0.18, footprint));
        cloud += mid * noiseGradient(2.07 * p + 7.5) * vec3(1.0, 2.07, 2.07);
        cloud += fine * noiseGradient(4.21 * p - 4.7) * vec3(1.0, 4.21, 4.21);
        cloud /= 1.0 + mid + fine;
    }
    return cloud;
}

vec3 palette(vec4 color) {
    return color.rgb * color.rgb * color.a;
}

vec3 starlight(vec3 ray, float pixelAngle, float phase) {
    if (Animation.y <= 0.0) return vec3(0.0);

    // Octahedral projection keeps the grid fixed in world space with no polar singularities.
    vec2 sky = ray.xy / (abs(ray.x) + abs(ray.y) + abs(ray.z));
    if (ray.z < 0.0) sky = (1.0 - abs(sky.yx)) * (step(vec2(0.0), sky) * 2.0 - 1.0);
    vec2 grid = sky * 156.0;
    vec2 cell = floor(grid);
    float seed = hash(cell);
    if (seed >= Animation.y * 0.36) return vec3(0.0);

    vec2 center = 0.28 + 0.44 * vec2(hash(cell + 17.0), hash(cell - 29.0));
    float brightness = hash(cell + 51.0);
    float brightStar = pow(brightness, 6.0);
    float radius = mix(0.026, 0.092, brightStar);
    float distanceToStar = length(fract(grid) - center);
    float filterWidth = clamp(pixelAngle * 105.0, 0.012, 0.16);
    float core = 1.0 - smoothstep(max(0.0, radius - filterWidth), radius + filterWidth, distanceToStar);
    float halo = 1.0 - smoothstep(radius * 0.55, 0.26, distanceToStar);
    float twinkle = 0.85 + 0.15 * sin(phase * (90.0 + floor(brightness * 180.0)) + seed * 61.0);
    vec3 temperature = mix(vec3(1.0, 0.79, 0.65), vec3(0.65, 0.81, 1.0), hash(cell + 83.0));
    float energy = core * mix(0.018, 0.43, brightStar) * min(1.0, radius * radius / (filterWidth * filterWidth))
                 + 0.034 * brightStar * halo * halo;
    return palette(StarColor) * temperature * energy * twinkle;
}

float ringDensity(float r, float filterWidth, bool ringlets) {
    float softEdge = 0.012 + filterWidth;
    float bounds = smoothstep(INNER_RING - softEdge, INNER_RING + softEdge, r)
                 * (1.0 - smoothstep(OUTER_RING - 1.5 * softEdge, OUTER_RING + softEdge, r));
    float cassini = smoothstep(1.76 - filterWidth, 1.76 + filterWidth, r)
                  * (1.0 - smoothstep(1.88 - filterWidth, 1.88 + filterWidth, r));
    float outerGap = smoothstep(2.045 - filterWidth, 2.045 + filterWidth, r)
                   * (1.0 - smoothstep(2.08 - filterWidth, 2.08 + filterWidth, r));
    float innerBand = smoothstep(1.33, 1.54, r) * (1.0 - smoothstep(1.71, 1.78, r));
    float bands = 0.30 + 0.48 * innerBand
                + 0.17 * cos(27.0 * r + 0.8)
                + 0.085 * sin(74.0 * r) * (1.0 - smoothstep(0.008, 0.032, filterWidth));
    if (ringlets) {
        float fine = 0.065 * sin(190.0 * r + 0.6 * sin(36.0 * r)) + 0.038 * sin(316.0 * r + 0.4);
        bands += fine * (1.0 - smoothstep(0.003, 0.014, filterWidth));
    }
    return bounds * (1.0 - cassini) * (1.0 - outerGap) * max(bands, 0.035);
}

float ringOpacity(float density, float incidence) {
    return 1.0 - exp(-density * RingColor.a / max(abs(incidence), 0.18));
}

float flow(float latitude) {
    return 0.023 + 0.007 * cos(latitude * 8.0 + 0.7)
                 + 0.003 * sin(latitude * 17.0) - 0.005 * latitude * latitude;
}

float storm(vec2 equatorial, float latitude, vec2 location, vec2 size, float time, float textureNoise) {
    float orbit = location.x + mod(time * flow(location.y), TAU);
    vec2 center = vec2(cos(orbit), sin(orbit));
    float facing = dot(equatorial, center);
    if (facing <= 0.0) return 0.0;

    // Project the sphere onto the storm's tangent plane to form a smooth oval without a longitude seam.
    vec2 uv = vec2(dot(equatorial, vec2(-center.y, center.x)), latitude - location.y) / size;
    float radius = length(uv);
    if (radius >= 1.2) return 0.0;
    vec2 winding = vec2(cos(2.8 * radius), sin(2.8 * radius));
    float filaments = sin(17.0 * radius + 3.2 * dot(uv, winding) + 2.4 * textureNoise);
    return (1.0 - smoothstep(0.43, 1.2, radius)) * (0.32 + 0.25 * filaments)
         - 0.30 * (1.0 - smoothstep(0.12, 0.44, radius));
}

vec3 shadePlanet(vec3 normal, vec3 point, vec3 ray, vec3 pole, float radius,
                 float pixelAngle, bool high, vec3 light) {
    vec3 axis = normalize(cross(vec3(0.0, 0.0, 1.0), pole));
    vec3 equator = cross(pole, axis);
    float latitude = dot(normal, pole);
    vec2 equatorial = vec2(dot(normal, axis), dot(normal, equator));
    float theta = mod(Animation.w * flow(latitude), TAU);
    vec2 turn = vec2(cos(theta), sin(theta));
    vec2 spun = vec2(dot(equatorial, turn), dot(equatorial, vec2(-turn.y, turn.x)));

    // Vary the warp most strongly along shear boundaries, where streaks roll into eddies.
    float lanes = latitude * 34.0;
    float shear = pow(abs(cos(lanes * 0.5 + 0.8)), 3.0);
    vec2 p = vec2(spun.x * 4.6 + spun.y * 2.1, latitude * 13.0);
    vec3 warp = noiseGradient(p * vec2(0.57, 0.85) + vec2(4.8, 2.5));
    vec2 warped = p + (0.22 + 0.58 * shear) * vec2(warp.z, warp.x - 0.5);
    float facing = clamp(dot(normal, -ray), 0.0, 1.0);
    vec3 clouds = cloudFbm(warped, high, 16.0 * pixelAngle / (radius * max(0.27, facing)));
    float warpedLatitude = lanes + 2.1 * (warp.x - 0.5) + 2.4 * (clouds.x - 0.5);
    float bands = 0.47 + 0.23 * sin(warpedLatitude) + 0.10 * cos(warpedLatitude * 2.15 + 0.5)
                + 0.36 * (clouds.x - 0.5);
    float storms = storm(equatorial, latitude, vec2(-1.22, -0.31), vec2(0.35, 0.125), Animation.w, clouds.x)
                 - 0.75 * storm(equatorial, latitude, vec2(-2.04, 0.34), vec2(0.24, 0.096), Animation.w, clouds.x);
    vec3 albedo = mix(palette(PlanetColor), palette(BandColor), smoothstep(0.05, 0.92, bands + storms));

    vec3 textureEast = axis * (4.6 * turn.x - 2.1 * turn.y) + equator * (4.6 * turn.y + 2.1 * turn.x);
    vec3 gradient = 0.016 * clouds.y * textureEast + (0.091 * clouds.z + 0.023 * warp.z) * pole;
    vec3 reliefNormal = normalize(normal - (gradient - dot(gradient, normal) * normal));
    float incidence = dot(normal, light);
    float wrap = smoothstep(-0.33, 0.48, incidence);
    float directLight = wrap * (0.30 + 0.92 * max(dot(reliefNormal, light), 0.0));
    float ringShadow = 0.0;
    float sunAngle = dot(light, pole);
    if (wrap > 0.0 && abs(sunAngle) > 0.001) {
        float toRing = -dot(point, pole) / sunAngle;
        if (toRing > 0.0) {
            float shadowRadius = length(point + light * toRing) / radius;
            ringShadow = ringOpacity(ringDensity(shadowRadius, 0.017, false), sunAngle);
        }
    }

    float limbDarkening = mix(0.58, 1.0, pow(facing, 0.53));
    float ambient = 0.010 + 0.037 * max(0.0, 1.0 - 2.0 * abs(latitude)) * (1.0 - wrap) * RingColor.a;
    vec3 ringLight = mix(vec3(0.20, 0.23, 0.27), RingColor.rgb, 0.63);
    float sunset = (1.0 - smoothstep(0.03, 0.29, abs(incidence + 0.05))) * (0.055 + 0.065 * (1.0 - facing));
    float fresnel = pow(1.0 - facing, 6.0);
    vec3 rim = palette(GlowColor) * fresnel * (0.018 + 0.35 * wrap + 0.14 * max(incidence, 0.0));
    vec3 surface = albedo * limbDarkening * (directLight * (1.0 - 0.84 * ringShadow) + ambient * ringLight);
    return surface + vec3(0.76, 0.24, 0.095) * albedo * sunset + rim;
}

vec3 finishColor(vec3 linearColor) {
    vec3 mapped = sqrt(1.0 - exp(-1.25 * linearColor));
    // Keep an empty sky black and fade dithering in below the visible gradients.
    ivec2 pixel = ivec2(gl_FragCoord.xy) & ivec2(3);
    float noise = ((BAYER[pixel.y * 4 + pixel.x] + 0.5) / 16.0 - 0.5) / 255.0;
    return clamp(mapped + noise * smoothstep(vec3(0.0), vec3(0.025), mapped), 0.0, 1.0);
}

void main() {
    vec3 viewRay = normalize(worldRay);
    float pixelAngle = max(length(dFdx(viewRay)), length(dFdy(viewRay)));
    float phase = Animation.x;
    bool high = Animation.z > 0.5;
    float radius = Geometry.x;
    float yaw = Geometry.y + 0.115 * sin(phase);
    float elevation = Geometry.z + 0.034 * sin(phase + 0.65);
    vec3 center = vec3(-sin(yaw) * cos(elevation), sin(elevation), cos(yaw) * cos(elevation));
    vec3 right = vec3(-cos(yaw), 0.0, -sin(yaw));
    vec3 up = cross(right, center);
    vec3 ray = transpose(mat3(right, up, center)) * viewRay;
    vec3 pole = vec3(-sin(Geometry.w) * 0.8930286, cos(Geometry.w) * 0.8930286, -0.45);
    vec3 origin = vec3(0.0, 0.0, -1.0);
    vec3 light = Light.xyz;

    // For a unit ray the quadratic reduces to its closest approach and discriminant.
    float closest = ray.z;
    float impact = length(ray.xy);
    float edge = max(0.00001, 0.58 * fwidth(impact));
    float coverage = 0.0;
    float planetDepth = 0.0;
    vec3 planet = vec3(0.0);
    if (closest > 0.0 && impact < radius + edge) {
        coverage = 1.0 - smoothstep(radius - edge, radius + edge, impact);
        planetDepth = closest - sqrt(max(0.0, (radius + impact) * (radius - impact)));
        vec3 hit = origin + ray * planetDepth;
        planet = shadePlanet(normalize(hit), hit, ray, pole, radius, pixelAngle, high, light);
    }

    vec3 ring = vec3(0.0);
    float opacity = 0.0;
    float ringDepth = 0.0;
    float denominator = dot(ray, pole);
    if (denominator < -0.001) {
        ringDepth = -dot(origin, pole) / denominator;
        if (coverage < 1.0 || ringDepth < planetDepth) {
            vec3 hit = origin + ray * ringDepth;
            float r = length(hit) / radius;
            if (r > INNER_RING - 0.07 && r < OUTER_RING + 0.07) {
                float filterWidth = clamp(0.55 * pixelAngle * ringDepth / (radius * max(abs(denominator), 0.13)), 0.0004, 0.042);
                float density = ringDensity(r, filterWidth, high);
                opacity = ringOpacity(density, denominator);
                float towardLight = -dot(hit, light);
                float lightImpact = length(hit + light * towardLight) / radius;
                float shadow = smoothstep(0.0, 0.10, towardLight / radius)
                             * (1.0 - smoothstep(0.94, 1.06, lightImpact));
                float lightIncidence = abs(dot(pole, light));
                float forward = pow(max(dot(ray, light), 0.0), 6.0);
                float shimmer = 0.96 + 0.04 * sin(48.0 * r + 7.0 * dot(hit / length(hit), vec3(0.8, 0.0, 0.6)) + phase * 24.0);
                float brightness = (0.25 + 0.38 * lightIncidence + 0.78 * forward) * (0.62 + 0.52 * density);
                ring = RingColor.rgb * RingColor.rgb * brightness * shimmer * (1.0 - 0.92 * shadow);
            }
        }
    }

    vec3 background = vec3(0.0);
    if (coverage < 1.0) {
        background = starlight(viewRay, pixelAngle, phase);
        if (closest > 0.0 && impact < radius * 1.16) {
            float altitude = clamp((impact / radius - 1.0) / 0.16, 0.0, 1.0);
            float sunward = smoothstep(-0.35, 0.65, dot(vec3(ray.xy / radius, 0.0), light));
            float glow = (exp2(-9.0 * altitude) - exp2(-9.0)) * (0.008 + 0.11 * sunward);
            background += palette(GlowColor) * glow;
        }
    }

    // Blend in depth order. At the sphere silhouette, both arcs still get correct coverage.
    vec3 color;
    if (ringDepth > planetDepth) {
        color = mix(mix(background, ring, opacity), planet, coverage);
    } else {
        color = mix(mix(background, planet, coverage), ring, opacity);
    }
    fragColor = vec4(finishColor(color), 1.0);
}
