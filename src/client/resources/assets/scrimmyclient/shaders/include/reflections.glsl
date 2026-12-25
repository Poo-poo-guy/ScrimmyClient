layout(std140) uniform ReflectionConfig {
    mat4 Projection;
    mat4 InverseProjection;
    mat4 View;
    vec4 CameraTime;
    vec4 Material; // strength, puddles, blur, darkness
    vec4 Trace;    // max distance, steps, blur taps, ripples
    vec4 Weather;  // rain level
    vec4 Sky;      // vanilla sky color, CustomSky active
    vec4 Drops[4]; // wrapped x, y, z, age in seconds (negative when unused)
};

uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;

const float SkyDepth = 1.0;

vec3 viewPosition(vec2 uv, float depth) {
    vec4 p = InverseProjection * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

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

// True for surfaces that face up. Only those get the wet coat, which keeps walls and plants dry.
bool facesUp(ivec2 pixel, ivec2 size, vec3 point) {
    vec3 left = neighborDelta(pixel - ivec2(1, 0), point, size);
    vec3 right = neighborDelta(pixel + ivec2(1, 0), point, size);
    vec3 down = neighborDelta(pixel - ivec2(0, 1), point, size);
    vec3 up = neighborDelta(pixel + ivec2(0, 1), point, size);
    vec3 dx = dot(left, left) < dot(right, right) ? -left : right;
    vec3 dy = dot(down, down) < dot(up, up) ? -down : up;
    vec3 crossProduct = cross(dx, dy);
    if (dot(crossProduct, crossProduct) < 1e-14) return false;
    return (transpose(mat3(View)) * normalize(crossProduct)).y > 0.9;
}
