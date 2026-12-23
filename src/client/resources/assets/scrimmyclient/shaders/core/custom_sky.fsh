#version 330

#moj_import <scrimmyclient:custom_sky.glsl>

in vec3 worldRay;
out vec4 fragColor;

const vec3 LIGHT = normalize(vec3(-0.695, 0.393, -0.602));
const float INNER_RING = 1.23;
const float OUTER_RING = 2.24;

float hash(vec2 p) {
    vec3 n = fract(vec3(p.xyx) * 0.1031);
    n += dot(n, n.yzx + 33.33);
    return fract((n.x + n.y) * n.z);
}

float noise(vec2 p) {
    vec2 cell = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(cell), hash(cell + vec2(1.0, 0.0)), f.x),
               mix(hash(cell + vec2(0.0, 1.0)), hash(cell + vec2(1.0)), f.x), f.y);
}

vec3 starlight(vec3 ray, float pixelAngle, float phase) {
    if (Animation.y <= 0.0) return vec3(0.0);

    // Octahedral projection keeps the grid fixed in world space with no polar singularities.
    vec2 sky = ray.xy / (abs(ray.x) + abs(ray.y) + abs(ray.z));
    if (ray.z < 0.0) sky = (1.0 - abs(sky.yx)) * (step(vec2(0.0), sky) * 2.0 - 1.0);
    vec2 grid = sky * 156.0;
    vec2 cell = floor(grid);
    float seed = hash(cell);
    if (seed >= Animation.y * 0.34) return vec3(0.0);

    vec2 center = 0.24 + 0.52 * vec2(hash(cell + 17.0), hash(cell - 29.0));
    float brightness = hash(cell + 51.0);
    float radius = mix(0.038, 0.11, brightness * brightness);
    float softness = clamp(pixelAngle * 105.0, 0.015, 0.16);
    float star = 1.0 - smoothstep(max(0.0, radius - softness), radius + softness,
                                 length(fract(grid) - center));
    // Integer harmonics keep the animation continuous when the shared phase wraps.
    float twinkle = 0.82 + 0.18 * sin(phase * (100.0 + floor(brightness * 220.0)) + seed * 61.0);
    float intensity = star * twinkle * mix(0.12, 0.55, pow(brightness, 4.0));
    return StarColor.rgb * StarColor.a * intensity * min(1.0, radius / softness);
}

float ringOpacity(float r, float edge) {
    float bounds = smoothstep(INNER_RING - edge, INNER_RING + edge, r)
                 * (1.0 - smoothstep(OUTER_RING - edge, OUTER_RING + edge, r));
    float gap = smoothstep(1.69 - edge, 1.69 + edge, r)
              * (1.0 - smoothstep(1.77 - edge, 1.77 + edge, r));
    float bands = 0.54 + 0.18 * sin(r * 38.0) + 0.12 * sin(r * 79.0 + 1.4);
    return bounds * (1.0 - gap) * bands * RingColor.a;
}

vec3 shadePlanet(vec3 normal, vec3 point, vec3 ray, vec3 ringNormal, float radius, float phase) {
    float theta = phase * 9.0;
    vec3 axis = normalize(cross(vec3(0.0, 0.0, 1.0), ringNormal));
    vec3 equator = cross(ringNormal, axis);
    float latitude = dot(normal, ringNormal);
    vec2 longitude = vec2(dot(normal, axis), dot(normal, equator));
    vec2 spun = mat2(cos(theta), sin(theta), -sin(theta), cos(theta)) * longitude;
    float broad = noise(vec2(3.0 * spun.x + 1.4 * spun.y, latitude * 8.0));
    float fine = noise(vec2(-7.0 * spun.y + 3.2 * spun.x, latitude * 22.0));
    float band = 0.50 + 0.30 * sin(latitude * 29.0 + broad * 1.8 + fine * 0.5)
               + 0.13 * sin(latitude * 62.0 + broad * 2.4) + (fine - 0.5) * 0.12;
    vec3 albedo = mix(PlanetColor.rgb * PlanetColor.a, BandColor.rgb * BandColor.a,
                      smoothstep(0.10, 0.87, band));

    float sun = dot(normal, LIGHT);
    float day = smoothstep(-0.16, 0.30, sun);
    float diffuse = day * (0.25 + 0.78 * max(sun, 0.0));
    float ringShadow = 0.0;
    float sunAngle = dot(LIGHT, ringNormal);
    if (day > 0.0 && abs(sunAngle) > 0.001) {
        float distanceToRing = -dot(point, ringNormal) / sunAngle;
        if (distanceToRing > 0.0) {
            float shadowRadius = length(point + LIGHT * distanceToRing) / radius;
            ringShadow = ringOpacity(shadowRadius, 0.018);
        }
    }

    float rim = pow(1.0 - max(0.0, dot(normal, -ray)), 3.2);
    vec3 atmosphere = GlowColor.rgb * GlowColor.a * rim * (0.07 + 0.32 * day);
    return albedo * (0.045 + diffuse * (1.0 - 0.86 * ringShadow)) + atmosphere;
}

void main() {
    vec3 viewRay = normalize(worldRay);
    float pixelAngle = max(length(dFdx(viewRay)), length(dFdy(viewRay)));
    float phase = Animation.x;
    float radius = Geometry.x;
    float yaw = Geometry.y + 0.115 * sin(phase);
    float elevation = Geometry.z + 0.034 * sin(phase + 0.65);
    vec3 center = vec3(-sin(yaw) * cos(elevation), sin(elevation), cos(yaw) * cos(elevation));
    vec3 right = vec3(-cos(yaw), 0.0, -sin(yaw));
    vec3 up = cross(right, center);
    vec3 ray = transpose(mat3(right, up, center)) * viewRay;
    vec3 ringNormal = vec3(-sin(Geometry.w) * 0.8930286, cos(Geometry.w) * 0.8930286, -0.45);
    vec3 origin = vec3(0.0, 0.0, -1.0);

    // Intersect in planet-centered space. The ray's closest point gives both the
    // sphere's near hit and the silhouette coverage used for antialiasing.
    float closest = ray.z;
    float impact = length(ray.xy);
    float coverage = 0.0;
    float planetDepth = 0.0;
    vec3 planet = vec3(0.0);
    if (closest > 0.0 && impact < radius + pixelAngle) {
        coverage = 1.0 - smoothstep(radius - pixelAngle, radius + pixelAngle, impact);
        planetDepth = closest - sqrt(max(0.0, radius * radius - impact * impact));
        vec3 hit = origin + ray * planetDepth;
        planet = shadePlanet(normalize(hit), hit, ray, ringNormal, radius, phase);
    }

    // The ring is a single plane. A full intersection depth lets the planet
    // cover the far arc while the near arc blends over the planet.
    vec3 ring = vec3(0.0);
    float opacity = 0.0;
    float ringDepth = 0.0;
    float denominator = dot(ray, ringNormal);
    if (denominator < -0.001 && (coverage < 1.0 || -dot(origin, ringNormal) / denominator < planetDepth)) {
        ringDepth = -dot(origin, ringNormal) / denominator;
        vec3 hit = origin + ray * ringDepth;
        float r = length(hit) / radius;
        if (r > INNER_RING - 0.03 && r < OUTER_RING + 0.03) {
            float edge = clamp(pixelAngle * ringDepth / (radius * max(abs(denominator), 0.16)), 0.002, 0.03);
            opacity = ringOpacity(r, edge);
            float behindPlanet = -dot(hit, LIGHT);
            float lightImpact = length(hit + LIGHT * behindPlanet) / radius;
            float shadow = smoothstep(0.0, 0.12, behindPlanet / radius)
                         * (1.0 - smoothstep(0.94, 1.06, lightImpact));
            float angleSignal = dot(normalize(hit), vec3(0.8, 0.0, 0.6));
            float shimmer = 0.91 + 0.09 * sin(r * 54.0 + angleSignal * 7.0 + phase * 24.0);
            float band = 0.74 + 0.21 * sin(r * 41.0 + 0.7);
            ring = RingColor.rgb * band * shimmer * (1.0 - 0.84 * shadow);
        }
    }

    vec3 background = vec3(0.0);
    if (coverage < 1.0) {
        background = starlight(viewRay, pixelAngle, phase);
        if (closest > 0.0 && impact < radius * 1.19) {
            float halo = max(0.0, 1.0 - max(0.0, impact / radius - 1.0) / 0.19);
            float sunward = smoothstep(-0.6, 0.8, dot(vec3(ray.xy / radius, 0.0), LIGHT));
            background += GlowColor.rgb * GlowColor.a * halo * halo * halo * (0.04 + 0.25 * sunward);
        }
    }
    if (ringDepth > planetDepth) {
        vec3 behind = mix(background, ring, opacity);
        fragColor = vec4(mix(behind, planet, coverage), 1.0);
    } else {
        vec3 surface = mix(background, planet, coverage);
        fragColor = vec4(mix(surface, ring, opacity), 1.0);
    }
}
