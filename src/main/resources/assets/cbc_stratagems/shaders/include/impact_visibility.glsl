// SPDX-License-Identifier: MIT
uniform int ResolvedScene;
uniform sampler2D CloudDepth;
uniform sampler2D CloudColor;
uniform sampler2D TranslucentDepth;
uniform sampler2D TranslucentColor;
uniform mat4 ProjMat;

float viewDistance(float depth) {
    return ProjMat[3][2] / (2.0 * depth - 1.0 + ProjMat[2][2]);
}

// Premultiplied radiance and coverage of the layers in front of this volume.
vec4 foregroundAt(ivec2 p, float depth, float halfWidth) {
    vec4 cloud = vec4(0.0), glass = vec4(0.0);
    float cloudZ = 1.0, glassZ = 1.0;
    if ((ResolvedScene & 1) != 0) {
        cloudZ = texelFetch(CloudDepth, p, 0).r;
        vec4 layer = texelFetch(CloudColor, p, 0);
        if (layer.a > 0.0 && cloudZ < 1.0) {
            float gap = viewDistance(depth) - viewDistance(cloudZ);
            cloud = layer * smoothstep(-halfWidth, halfWidth, gap);
        }
    }
    if ((ResolvedScene & 2) != 0) {
        glassZ = texelFetch(TranslucentDepth, p, 0).r;
        if (depth > glassZ) {
            vec4 layer = texelFetch(TranslucentColor, p, 0);
            if (layer.a > 0.0) glass = layer;
        }
    }
    return cloudZ < glassZ ? cloud + (1.0 - cloud.a) * glass : glass + (1.0 - glass.a) * cloud;
}
