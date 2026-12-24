#moj_import <scrimmyclient:aurora.glsl>

// Full strength at and below the horizon, so the band meets fogged terrain without a seam.
vec3 sampleHorizonGlow(vec3 direction) {
    if (AuroraHorizonShape.x <= 0.0) return vec3(0.0);
    float e = asin(clamp(direction.y, 0.0, 1.0)) / AuroraHorizonShape.x;
    return AuroraHorizon.rgb * mix(exp(-2.2 * e), exp(-4.0 * e * e), 0.6);
}
