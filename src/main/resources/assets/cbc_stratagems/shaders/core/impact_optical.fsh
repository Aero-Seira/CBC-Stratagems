#version 150
// SPDX-License-Identifier: MIT
#moj_import <cbc_stratagems:impact_visibility.glsl>
uniform sampler2D Sampler0;
in vec2 lensUV;
in vec4 energy;
in vec3 viewPosition;
out vec4 radiance;

void main() {
    radiance = energy * texture(Sampler0, lensUV);
    // The luminous volume straddles a passing cloud. Use its projected size in view-space blocks.
    float uvStep = max(length(dFdx(lensUV)), length(dFdy(lensUV)));
    float pixelSize = max(length(dFdx(viewPosition)), length(dFdy(viewPosition)));
    float width = uvStep > .00001 ? clamp(.12 * pixelSize / uvStep, .75, 28.0) : .75;
    radiance.a *= 1.0 - foregroundAt(ivec2(gl_FragCoord.xy), gl_FragCoord.z, width).a;
}
