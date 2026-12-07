#version 150

uniform sampler2D DepthSampler;
uniform mat4 InvViewProjMat;
uniform vec2 ArenaCenterOffset;
uniform vec2 ArenaOuterRadius;
uniform int ArenaShape;
uniform float FogBandWidth;
uniform vec4 FogColor;
uniform float TransitionAlpha;

in vec2 texCoord;

out vec4 fragColor;

void main() {
    if (TransitionAlpha <= 0.001) {
        discard;
    }

    float depth = texture(DepthSampler, texCoord).r;
    // Sky pixels sit at depth 1.0 — never overwrite sky, clouds, sun, moon, or stars
    if (depth >= 0.999999) {
        discard;
    }

    vec4 clipPos = vec4(texCoord * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    vec4 relWorld4 = InvViewProjMat * clipPos;
    if (abs(relWorld4.w) < 1e-6) {
        discard;
    }
    vec3 relWorldPos = relWorld4.xyz / relWorld4.w;

    // Horizontal offset of this fragment from the ARENA CENTER in blocks (camera-position invariant)
    vec2 p = abs(relWorldPos.xz - ArenaCenterOffset);

    float distInward;
    if (ArenaShape == 1) {
        // CIRCLE
        distInward = ArenaOuterRadius.x - length(p);
    } else if (ArenaShape == 2) {
        // DIAMOND (Euclidean perpendicular distance inward from |x| + |z| = R)
        distInward = (ArenaOuterRadius.x - (p.x + p.y)) * 0.70710678;
    } else if (ArenaShape == 3) {
        // RECTANGLE
        distInward = min(ArenaOuterRadius.x - p.x, ArenaOuterRadius.y - p.y);
    } else {
        // SQUARE (default: 0)
        distInward = ArenaOuterRadius.x - max(p.x, p.y);
    }

    float t = clamp(1.0 - (distInward / max(FogBandWidth, 1.0)), 0.0, 1.0);
    float fogFactor = t * t * (3.0 - 2.0 * t) * TransitionAlpha;

    if (fogFactor <= 0.002) {
        discard;
    }

    fragColor = vec4(FogColor.rgb, fogFactor);
}
