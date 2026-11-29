#version 150
// SPDX-License-Identifier: MIT
#moj_import <cbc_stratagems:impact_visibility.glsl>
#moj_import <fog.glsl>

uniform sampler2D Sampler0;
uniform sampler2D WorldDepth;
uniform int HasWorldDepth;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
in vec4 pages;
in vec3 phase;
in vec4 lighting;
in float distanceToEye;
out vec4 pixel;

void main() {
    vec4 older = texture(Sampler0, pages.xy);
    vec4 newer = texture(Sampler0, pages.zw);
    // Interpolate covered area and radiance together to keep torn edges free of dark fringes.
    vec2 weights = vec2(older.a * (1.0-phase.x), newer.a * phase.x);
    float area = weights.x + weights.y;
    if (area <= 0.0) discard;
    float alpha = area * lighting.a;
    if (HasWorldDepth != 0) {
        // Compare in view-space blocks. The copied depth is independent of these color-only quads.
        float worldZ = texelFetch(WorldDepth, ivec2(gl_FragCoord.xy), 0).r;
        if (worldZ < 1.0) {
            float surface = viewDistance(worldZ);
            float gap = surface - 1.0 / gl_FragCoord.w;
            alpha *= smoothstep(0.0, max(0.12, 3.0 * phase.z), gap);
        }
    }
    if (alpha <= 0.0) discard;
    vec3 pigment = (older.rgb*weights.x + newer.rgb*weights.y) / area;
    vec3 skyFill = mix(pigment, vec3(.81, .83, .86), .30 * phase.y);
    pixel = linear_fog(vec4(skyFill * lighting.rgb, alpha), distanceToEye, FogStart, FogEnd, FogColor);
    // Keep the foreground cloud's color even when many smoke sprites overlap behind it.
    vec4 front = foregroundAt(ivec2(gl_FragCoord.xy), gl_FragCoord.z, max(.4, 6.0 * phase.z));
    pixel.rgb = front.rgb + (1.0 - front.a) * pixel.rgb;
}
