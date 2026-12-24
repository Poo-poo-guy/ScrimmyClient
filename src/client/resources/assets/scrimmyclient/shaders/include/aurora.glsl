layout(std140) uniform AuroraConfig {
    mat4 AuroraCameraToWorld;
    vec4 AuroraOptics;    // tangent half FOV, angular pixel width
    vec4 AuroraTime;      // curtain time, sky time, padding, intensity
    vec4 AuroraShape;     // coverage, detail, quality, rainbow
    vec4 AuroraStars;     // density, meteors per minute, brightness
    vec4 AuroraHorizon;   // glow color with intensity applied
    vec4 AuroraHorizonShape; // band height in radians
    vec4 AuroraBase;
    vec4 AuroraAccent;
};
