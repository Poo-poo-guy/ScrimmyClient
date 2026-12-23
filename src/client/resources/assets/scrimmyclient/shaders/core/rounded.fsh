#version 330

#ifdef GLASS
uniform sampler2D Sampler0;
#endif
in vec4 vertexColor;
in vec2 localPosition;
flat in vec2 halfSize;
flat in float radius;
flat in int kind;
out vec4 fragColor;

void main() {
    vec2 q = abs(localPosition) - halfSize + radius;
    float distanceToEdge = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
    // Derivatives keep the rim one framebuffer pixel wide at either GUI scale.
    float pixel = max(fwidth(distanceToEdge), 0.0001);
    float coverage = 1.0 - smoothstep(-0.5 * pixel, 0.5 * pixel, distanceToEdge);
    vec4 color = vertexColor;
#ifdef GLASS
    vec2 sceneUv = gl_FragCoord.xy / vec2(textureSize(Sampler0, 0));
    color.rgb = mix(color.rgb, texture(Sampler0, sceneUv).rgb, float(kind) / 255.0);
#else
    if (kind == 1 || kind == 3) {
        float thickness = kind == 3 ? BORDER_WIDTH : 1.0;
        float inner = 1.0 - smoothstep(-(thickness + 0.5) * pixel, -(thickness - 0.5) * pixel, distanceToEdge);
        float line = max(0.0, coverage - inner);
        if (kind == 3) {
            float vertical = clamp((localPosition.y + halfSize.y) / (2.0 * halfSize.y), 0.0, 1.0);
            float rim = mix(BORDER_TOP, BORDER_BOTTOM, vertical);
            float inset = 1.0 - smoothstep(-(BORDER_WIDTH + 1.5) * pixel, -(BORDER_WIDTH + 0.5) * pixel, distanceToEdge);
            float highlight = max(0.0, inner - inset) * (1.0 - smoothstep(0.0, HIGHLIGHT_DEPTH, vertical));
            coverage = line * rim + highlight * TOP_HIGHLIGHT * color.r;
            color.rgb = vec3(1.0);
        } else {
            coverage = line;
        }
    } else if (kind == 2) {
        float outside = max(distanceToEdge, 0.0) / SHADOW_FALLOFF;
        coverage = exp(-outside * outside) * (1.0 - coverage);
    }
#endif
    color.a *= coverage;
    if (color.a < 0.001) discard;
    fragColor = color;
}
