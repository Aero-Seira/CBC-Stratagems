#version 150
// SPDX-License-Identifier: MIT
in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ProjMat;
uniform mat4 ModelViewMat;
out vec2 lensUV;
out vec4 energy;
out vec3 viewPosition;

void main() {
    lensUV = UV0;
    energy = Color;
    viewPosition = (ModelViewMat * vec4(Position, 1.0)).xyz;
    gl_Position = ProjMat * vec4(viewPosition, 1.0);
}
