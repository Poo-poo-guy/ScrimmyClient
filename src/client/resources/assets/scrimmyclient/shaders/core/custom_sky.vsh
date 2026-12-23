#version 330

#moj_import <minecraft:projection.glsl>
#moj_import <scrimmyclient:custom_sky.glsl>

out vec3 worldRay;

void main() {
    vec2 uv = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
    vec4 clip = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
    // Interpolate the unnormalized ray to preserve the perspective across the triangle.
    worldRay = mat3(CameraToWorld) * (inverse(ProjMat) * clip).xyz;
    gl_Position = clip;
}
