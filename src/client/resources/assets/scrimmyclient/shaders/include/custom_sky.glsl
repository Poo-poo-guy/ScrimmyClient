layout(std140) uniform CustomSky {
    mat4 CameraToWorld;
    vec4 PlanetColor;
    vec4 BandColor;
    vec4 RingColor;
    vec4 GlowColor;
    vec4 StarColor;
    vec4 Geometry;   // Sine of angular radius, horizontal angle, height, ring tilt
    vec4 Animation;  // Shared periodic phase, star density, high quality, elapsed motion seconds
    vec4 Optics;     // Tangents of the horizontal and vertical half fields of view
    vec4 Light;      // Unit light direction in planet space
};
