#version 330

#moj_import <scrimmyclient:reflections.glsl>

uniform sampler2D Reflection;

in vec2 screenUv;
out vec4 fragColor;

vec4 upsample(vec2 uv, float depth) {
    ivec2 fullSize = textureSize(SceneDepth, 0);
    ivec2 layerSize = textureSize(Reflection, 0);
    if (all(equal(fullSize, layerSize))) return texture(Reflection, uv);

    vec2 cell = uv * vec2(layerSize) - 0.5;
    ivec2 lower = ivec2(floor(cell));
    vec2 fraction = fract(cell);
    vec3 point = viewPosition(uv, depth);
    float tolerance = max(0.055, abs(point.z) * 0.020);
    vec4 result = vec4(0.0);
    float total = 0.0;
    for (int y = 0; y <= 1; ++y) {
        for (int x = 0; x <= 1; ++x) {
            ivec2 tap = clamp(lower + ivec2(x, y), ivec2(0), layerSize - 1);
            vec2 tapUv = (vec2(tap) + 0.5) / vec2(layerSize);
            ivec2 fullPixel = ivec2(tapUv * vec2(fullSize));
            float tapDepth = texelFetch(SceneDepth, fullPixel, 0).r;
            if (tapDepth >= SkyDepth) continue;
            vec3 tapPoint = viewPosition((vec2(fullPixel) + 0.5) / vec2(fullSize), tapDepth);
            float dz = abs(tapPoint.z - point.z);
            float weight = (x == 0 ? 1.0 - fraction.x : fraction.x)
                    * (y == 0 ? 1.0 - fraction.y : fraction.y)
                    * (1.0 - smoothstep(tolerance * 0.4, tolerance, dz));
            vec4 value = texelFetch(Reflection, tap, 0);
            result += vec4(value.rgb * value.a, value.a) * weight;
            total += weight;
        }
    }
    if (result.a < 1e-5) return vec4(0.0);
    return vec4(result.rgb / result.a, result.a / max(0.55, total));
}

void main() {
    vec4 base = texture(SceneColor, screenUv);
    float depth = texture(SceneDepth, screenUv).r;
    fragColor = base;
    if (depth >= SkyDepth) return;
    vec4 layer = upsample(screenUv, depth);
    if (layer.a <= 0.0) return;
    float damp = sqrt(layer.a) * 0.16;
    float luma = dot(base.rgb, vec3(0.2126, 0.7152, 0.0722));
    vec3 wetBase = mix(vec3(luma), base.rgb, 1.0 + damp * 0.65) * (1.0 - damp);
    fragColor = vec4(mix(clamp(wetBase, 0.0, 1.0), layer.rgb, layer.a), base.a);
}
