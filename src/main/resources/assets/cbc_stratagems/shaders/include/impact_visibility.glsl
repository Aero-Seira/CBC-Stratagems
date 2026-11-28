// SPDX-License-Identifier: MIT
uniform int ResolvedScene;
uniform sampler2D CloudDepth;
uniform sampler2D CloudColor;
uniform sampler2D TranslucentDepth;
uniform sampler2D TranslucentColor;

// A cloud or water surface between this fragment and the camera already
// contributed its color in the Fabulous resolve. Preserve its coverage.
float transmissionAt(ivec2 p, float depth) {
    if (ResolvedScene == 0) return 1.0;
    float cloud = ResolvedScene == 1 && depth > texelFetch(CloudDepth,p,0).r ? texelFetch(CloudColor,p,0).a : 0.0;
    float glass = depth > texelFetch(TranslucentDepth,p,0).r ? texelFetch(TranslucentColor,p,0).a : 0.0;
    return (1.0-cloud)*(1.0-glass);
}

float transmission() {
    return transmissionAt(ivec2(gl_FragCoord.xy), gl_FragCoord.z);
}
