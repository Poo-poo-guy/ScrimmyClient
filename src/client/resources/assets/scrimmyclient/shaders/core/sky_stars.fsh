#version 330

#moj_import <scrimmyclient:sky_stars.glsl>

in vec3 worldRay;
out vec4 fragColor;

void main() {
    fragColor = vec4(sampleSkyStars(normalize(worldRay)), 1.0);
}
