#version 330
#moj_import <minecraft:dynamictransforms.glsl>
// This projection is captured before Minecraft applies walking bob and hurt shake.
layout(std140) uniform BlockEspProjection { mat4 ProjMat; };
in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Animation;
in vec3 Normal;
out vec4 vertexColor;
noperspective out float edge;
flat out int ribbon;

#moj_import <scrimmyclient:block_esp_clip.glsl>

void main() {
    bool tracer = abs(UV2.x) == 2000;
    vec3 center = tracer ? Position : Position - Normal * 0.502;
    int bits = (UV1.x & 65535) | ((UV1.y & 65535) << 16);
    vec3 otherPoint = vec3(UV0, intBitsToFloat(bits));
    vec4 eye = ModelViewMat * vec4(Position, 1.0);
    vec4 other = ModelViewMat * vec4(otherPoint, 1.0);
    if (tracer) {
        // Feet uses the same camera-relative world transform as the block centers.
        // Crosshair is exactly 0.15 blocks along the current render camera's forward axis.
        vec4 start = ModelViewMat * vec4(TextureMat[2].xyz, 1.0);
        if (UV2.y > 0) eye = start;
        else other = start;
    }
    ribbon = UV2.x == 0 ? 0 : 1;
    float side = float(UV2.x) / (tracer ? 2000.0 : 1000.0);
    edge = side * (UV2.y < 0 ? -1.0 : 1.0);
    // The same captured perspective near plane is used by the CPU box support test.
    // A tiny inward bias avoids roundoff putting a clipped endpoint outside the GPU plane.
    float nearPlane = ProjMat[3][2] / (ProjMat[2][2] - 1.0) + 0.00001;
    bool visible = ribbon == 0 || clipNear(eye, other, nearPlane);
    vec4 clip = ProjMat * eye;
    if (ribbon == 1 && visible) {
        other = ProjMat * other;
        vec2 viewport = max(ColorModulator.xy, vec2(1.0));
        vec2 direction = (other.xy / other.w - clip.xy / clip.w) * viewport;
        float lengthSquared = dot(direction, direction);
        vec2 normal = lengthSquared > 0.000001 ? vec2(-direction.y, direction.x) * inversesqrt(lengthSquared) : vec2(1.0, 0.0);
        float halfWidth = float(abs(UV2.y)) / 200.0 + 0.75;
        clip.xy += normal * side * halfWidth * 2.0 / viewport * clip.w;
    }
    // All four rejected ribbon vertices coincide outside the clip volume.
    gl_Position = visible ? clip : vec4(0.0, 0.0, 2.0, 1.0);
    float seconds = TextureMat[1].w;
    float opacity = Animation.z + (Animation.x - Animation.z) * exp(-max(0.0, seconds - Animation.y) * TextureMat[3].x);
    opacity *= 1.0 - TextureMat[2].w * min(1.0, length(center - TextureMat[0].xyz) / TextureMat[0].w);
    opacity *= 1.0 - TextureMat[3].y * (0.5 + 0.5 * sin(seconds * TextureMat[3].z * 6.2831853));
    vertexColor = vec4(Color.rgb, Color.a * ColorModulator.z * opacity);
}
