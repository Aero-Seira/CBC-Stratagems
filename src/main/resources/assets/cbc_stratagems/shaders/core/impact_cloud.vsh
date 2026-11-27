#version 150
// SPDX-License-Identifier: MIT
#moj_import <fog.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;
uniform sampler2D Sampler2;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int FogShape;
out vec4 pages;
out vec2 phase;
out vec4 lighting;
out float distanceToEye;

void main() {
    pages = vec4(UV0, vec2(UV1) / 32767.0);
    phase = Normal.xy;
    lighting = Color * texelFetch(Sampler2, UV2 / 16, 0);
    distanceToEye = fog_distance(Position, FogShape);
    gl_Position = (ProjMat * ModelViewMat) * vec4(Position, 1.0);
}
