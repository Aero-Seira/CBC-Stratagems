#version 150
// SPDX-License-Identifier: MIT
#moj_import <cbc_stratagems:impact_visibility.glsl>
uniform sampler2D Sampler0;
in vec2 lensUV;
in vec4 energy;
out vec4 radiance;

void main() {
    radiance = energy * texture(Sampler0, lensUV);
    radiance.a *= transmission();
}
