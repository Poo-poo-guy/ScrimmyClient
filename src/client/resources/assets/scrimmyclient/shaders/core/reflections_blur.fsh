#version 330

#moj_import <scrimmyclient:reflections.glsl>

uniform sampler2D Reflection;

in vec2 screenUv;
out vec4 fragColor;

// Three passes: a long vertical one, a fine vertical one that fills its gaps, then a short
// horizontal one. The result is the stretched streak that wet ground shows.
void main() {
    vec4 center = texture(Reflection, screenUv);
    float spread = center.a > 0.0 ? center.a : 0.5;
    float taps = floor(Trace.z * 0.5);
    float radius = Material.z * spread;
#if defined(BLUR_HORIZONTAL)
    vec2 stride = vec2(radius * 0.012, 0.0) / taps;
#elif defined(BLUR_FINE)
    vec2 stride = vec2(0.0, radius * 0.11) / (taps * taps * 2.0);
#else
    vec2 stride = vec2(0.0, radius * 0.11) / taps;
#endif
    vec4 sum = vec4(0.0);
    float total = 0.0;
    for (float i = -taps; i <= taps; i += 1.0) {
        vec4 value = texture(Reflection, clamp(screenUv + stride * i, vec2(0.001), vec2(0.999)));
        if (value.a <= 0.0) continue;
        float weight = exp(-2.5 * i * i / (taps * taps));
        sum += value * weight;
        total += weight;
    }
    fragColor = total > 0.0 ? sum / total : vec4(0.0);
}
