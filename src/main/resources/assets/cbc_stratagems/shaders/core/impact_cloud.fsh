#version 150
// SPDX-License-Identifier: MIT
#moj_import <cbc_stratagems:impact_visibility.glsl>
#moj_import <fog.glsl>

uniform sampler2D Sampler0;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
in vec4 pages;
in vec2 phase;
in vec4 lighting;
in float distanceToEye;
out vec4 pixel;

void main() {
    vec4 older = texture(Sampler0, pages.xy);
    vec4 newer = texture(Sampler0, pages.zw);
    // Interpolate covered area and radiance together to keep torn edges free of dark fringes.
    vec2 weights = vec2(older.a * (1.0-phase.x), newer.a * phase.x);
    float area = weights.x + weights.y;
    float alpha = area * lighting.a * transmission();
    if (alpha < 0.001) discard;
    vec3 pigment = (older.rgb*weights.x + newer.rgb*weights.y) / area;
    vec3 skyFill = mix(pigment, vec3(.81, .83, .86), .30 * phase.y);
    pixel = linear_fog(vec4(skyFill * lighting.rgb, alpha), distanceToEye, FogStart, FogEnd, FogColor);
}
