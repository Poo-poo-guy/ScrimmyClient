layout(std140) uniform ReflectionConfig {
    mat4 Projection;
    mat4 InverseProjection;
    mat4 View;
    vec4 CameraTime;
    vec4 Material; // intensity, coverage, roughness, Fresnel
    vec4 Trace;    // max distance, steps, taps, side strength
    vec4 Weather;  // rain level, ripples, sky tint
    vec4 Sky;
};

uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;

const float SkyDepth = 1.0;

vec3 viewPosition(vec2 uv, float depth) {
    vec4 p = InverseProjection * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}
