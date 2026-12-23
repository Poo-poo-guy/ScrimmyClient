#version 330

#moj_import <scrimmyclient:aurora.glsl>

out vec3 worldRay;
void main() {
    vec2 uv = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
    vec2 clip = uv * 2.0 - 1.0;
    worldRay = mat3(AuroraCameraToWorld) * vec3(clip * AuroraOptics.xy, -1.0);
    gl_Position = vec4(clip, 1.0, 1.0);
}
