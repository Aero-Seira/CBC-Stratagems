#version 150
// SPDX-License-Identifier: MIT
in vec3 Position;
uniform mat4 ViewProjection;
flat out vec3 eye;
out vec3 ray;

void main() {
    // Unproject once per triangle vertex, including camera bob and off-axis projections.
    mat4 inv = inverse(ViewProjection);
    vec4 origin = inv * vec4(0, 0, -1, 0);
    eye = origin.xyz / origin.w;
    vec4 nearPoint = inv * vec4(Position.xy, -1, 1);
    ray = nearPoint.xyz / nearPoint.w - eye;
    gl_Position = vec4(Position.xy, 0, 1);
}
