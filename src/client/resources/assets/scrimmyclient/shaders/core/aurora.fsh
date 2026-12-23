#version 330

#moj_import <scrimmyclient:aurora_sample.glsl>

in vec3 worldRay;
out vec4 fragColor;
void main() {
    vec3 color = sampleAuroraCurtains(normalize(worldRay));
    ivec2 p = ivec2(gl_FragCoord.xy) & ivec2(3);
    int q = ((p.x ^ p.y) & 1) * 8 + (p.y & 1) * 4 + ((p.x ^ p.y) & 2) + ((p.y & 2) >> 1);
    color += ((float(q) + 0.5) / 16.0 - 0.5) / 255.0 * smoothstep(vec3(0.0), vec3(0.02), color);
    fragColor = vec4(max(color, 0.0), 1.0);
}
