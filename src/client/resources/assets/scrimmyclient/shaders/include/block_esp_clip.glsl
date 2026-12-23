// Must run in eye space, before perspective division and ribbon extrusion.
bool clipNear(inout vec4 a, inout vec4 b, float nearPlane) {
    if (a.z > -nearPlane && b.z > -nearPlane) return false;
    if (a.z > -nearPlane) {
        a = mix(a, b, (-nearPlane - a.z) / (b.z - a.z));
        a.z = -nearPlane;
    } else if (b.z > -nearPlane) {
        b = mix(b, a, (-nearPlane - b.z) / (a.z - b.z));
        b.z = -nearPlane;
    }
    return true;
}
