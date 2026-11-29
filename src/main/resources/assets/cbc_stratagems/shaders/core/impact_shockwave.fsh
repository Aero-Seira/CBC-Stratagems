#version 150
// SPDX-License-Identifier: MIT
#moj_import <cbc_stratagems:impact_visibility.glsl>
uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;
uniform int HasScene;
uniform mat4 ViewProjection;
uniform vec4 Shell;
uniform vec2 Viewport;
uniform vec2 GrainPhase;
uniform float Strength;
uniform float Fusion;
flat in vec3 eye;
in vec3 ray;
out vec4 pixel;

// Nearest surface along a ray. At the silhouette, b is the tangent distance.
float surface(vec3 dir, vec3 center, float c, out float discriminant) {
    float b = dot(dir, center);
    discriminant = b*b - c;
    float root = sqrt(max(0.0, discriminant));
    return c >= 0.0 ? b-root : b+root;
}

float windowDepth(vec4 clip) {
    return .5 + .5*clip.z/clip.w;
}

float grain(vec2 cell) {
    vec3 p = fract((cell + GrainPhase).xyx * vec3(.1031,.0917,.0873));
    p += dot(p, p.yzx + 14.71);
    return fract((p.x+p.z)*p.y);
}

void main() {
    float cell = max(1.0, floor(Viewport.y/216.0 + .5));
    vec2 tile = floor(gl_FragCoord.xy/cell);
    vec2 midpoint = (tile+.5)*cell;
    vec3 dx = dFdx(ray), dy = dFdy(ray);
    vec3 tileRay = ray + dx*(midpoint.x-gl_FragCoord.x) + dy*(midpoint.y-gl_FragCoord.y);
    vec3 center = Shell.xyz-eye, dir = normalize(ray);
    float c = dot(center,center)-Shell.w*Shell.w, disc;
    float travel = surface(dir, center, c, disc);
    if (disc < 0.0 || travel <= 0.0 || (c < 0.0 && travel > 8.0)) discard;
    vec4 clip = ViewProjection * vec4(eye+travel*dir, 1);
    float depth = windowDepth(clip);
    if (depth < 0.0 || depth > 1.0) discard;
    float transmission = 1.0 - foregroundAt(ivec2(gl_FragCoord.xy), depth, 1.0).a;
    if (transmission <= 0.0) discard;
    gl_FragDepth = depth;

    vec3 tileDir = normalize(tileRay);
    float tileTravel = surface(tileDir, center, c, disc);
    if (disc < 0.0) discard;
    vec3 tileHit = tileTravel*tileDir;
    vec3 normal = normalize(tileHit-center);
    float cosine = abs(dot(normal,tileDir));
    float noise = grain(tile);
    // Broad pockets of moist air interrupt the rim. All variation is constant inside a pixel cell.
    vec2 bank = tile/14.0, patch = smoothstep(vec2(0),vec2(1),fract(bank));
    vec2 base = floor(bank);
    float moisture = mix(mix(grain(base),grain(base+vec2(1,0)),patch.x),
                         mix(grain(base+vec2(0,1)),grain(base+1.0),patch.x),patch.y);
    float grazing = 1.0-smoothstep(.075, mix(.37,.30,Fusion), cosine);
    float echo = Fusion*.88*(1.0-smoothstep(.025,.072,abs(cosine-(.40+.055*moisture))));
    float level = floor(clamp(max(grazing,echo)*(1.65+1.95*moisture)+noise,0.0,3.0));
    float vapor = level*.24;
    // The shaded fringe gives bright sky an edge too. Keep the two fusion crests distinct.
    vec3 crest = mix(vec3(1,.94,.76), echo > grazing ? vec3(1,.91,.85) : vec3(1,.97,.89), Fusion);
    vec3 fringe = mix(vec3(.61,.52,.40), vec3(.77,.70,.67), Fusion);
    vec3 rim = level == 1.0 ? fringe : crest;

    // Bend whole pixel cells along the projected surface normal. Keep clear air between wisps.
    float bend = 0.0;
    vec3 air = vec3(0);
    if (HasScene != 0) {
        vec4 tileClip = ViewProjection*vec4(eye+tileHit,1);
        vec4 slope = ViewProjection*vec4(normal,0);
        vec2 radial = (slope.xy*tileClip.w - tileClip.xy*slope.w)*Viewport;
        radial /= max(length(radial), .00001);
        float shear = (.45 + 2.25*(1.0-cosine) + .7*Fusion) * (.72+.48*noise);
        shear *= 1.0 + .65*(1.0-cosine*cosine);
        vec2 stepCells = round(radial*shear);
        ivec2 tap = clamp(ivec2(midpoint+cell*stepCells), ivec2(0), ivec2(Viewport)-1);
        vec2 shift = vec2(tap)+.5-gl_FragCoord.xy;
        vec3 tapDir = normalize(ray+dx*shift.x+dy*shift.y);
        float tapTravel = surface(tapDir, center, c, disc);
        float tapDepth = windowDepth(ViewProjection*vec4(eye+tapTravel*tapDir,1));
        // A displaced tap must not pull a foreground silhouette into adjacent clear air.
        if (tapTravel > 0.0 && texelFetch(SceneDepth,tap,0).r >= tapDepth
                && foregroundAt(tap,tapDepth,1.0).a == 0.0) {
            air = texelFetch(SceneColor,tap,0).rgb;
            bend = .16 + .66*(1.0-cosine);
        }
    }
    float alpha = vapor + bend*(1.0-vapor);
    if (alpha <= 0.0) discard;
    pixel = vec4((rim*vapor + air*bend*(1.0-vapor))/alpha, alpha*Strength*transmission);
}
