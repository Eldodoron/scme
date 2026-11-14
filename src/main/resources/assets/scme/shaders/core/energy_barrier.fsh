#version 150

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float GameTime;
uniform int scme_isInArena;
uniform vec3 scme_arenaCenter;
uniform vec2 scme_arenaRadius;

in vec4 vertexColor;
in vec2 texCoord0;
in vec3 viewSpacePos;

out vec4 fragColor;

float hexDist(vec2 p) {
    p = abs(p);
    return max(dot(p, normalize(vec2(1.0, 1.7320508))), p.x);
}

float hexGridMask(vec2 uv) {
    vec2 r = vec2(1.0, 1.7320508);
    vec2 h = r * 0.5;
    vec2 a = mod(uv, r) - h;
    vec2 b = mod(uv - h, r) - h;
    vec2 gv = dot(a, a) < dot(b, b) ? a : b;
    float d = 0.5 - hexDist(gv);
    return smoothstep(0.08, 0.0, d);
}

void main() {
    float t = GameTime * 1200.0;
    vec2 waveUv = texCoord0 + vec2(
        sin(texCoord0.y * 6.2831853 + t * 2.5) * 0.012,
        cos(texCoord0.x * 6.2831853 - t * 2.0) * 0.012
    );

    vec4 texColor = texture(Sampler0, waveUv);
    vec4 base = texColor * vertexColor * ColorModulator;
    if (base.a < 0.01) {
        discard;
    }

    // Procedural hexagonal energy shimmer & view-angle Fresnel rim highlight
    float hexLine = hexGridMask(texCoord0 * 3.0) * (0.85 + 0.15 * sin(t * 3.5 + texCoord0.y * 4.0));
    vec3 viewDir = normalize(-viewSpacePos);
    float fresnel = pow(1.0 - clamp(abs(viewDir.z), 0.0, 1.0), 2.0) * 0.22;

    vec3 finalRgb = clamp(base.rgb + base.rgb * (hexLine * 0.18 + fresnel), 0.0, 1.0);
    float uniformKeepAlive = (float(scme_isInArena) + scme_arenaCenter.x + scme_arenaRadius.x) * 0.0;
    float finalAlpha = clamp(base.a + base.a * (hexLine * 0.10 + fresnel * 0.5) + uniformKeepAlive, 0.0, 1.0);

    fragColor = vec4(finalRgb, finalAlpha);
}
