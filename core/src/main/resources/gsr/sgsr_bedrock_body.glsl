// ============================================================================================
//  Snapdragon(TM) Game Super Resolution (SGSR v1) for Minecraft Bedrock's "Upscaling" material
//
//  Replaces the TAAU fragment pass of RenderDragon's Upscaling.material.bin.
//  The upscaling core is a port of Qualcomm's official SGSR1 shader
//  (sgsr1_shader_mobile_edge_direction.frag, https://github.com/SnapdragonStudios/snapdragon-gsr)
//
//    Copyright (c) 2025, Qualcomm Innovation Center, Inc. All rights reserved.
//    SPDX-License-Identifier: BSD-3-Clause
//
//  Bedrock integration (texelFetch sampling, jitter compensation, HDR handling and the optional
//  temporal accumulation) is part of MCPE GSR.
//
//  This file is only the body of the shader. The patcher prepends the #version line and the
//  uniform / in / out declarations copied verbatim from the game's own shader, followed by the
//  GSR_* configuration defines, so the uniform interface always matches the installed game.
//
//  Uniforms provided by the game (from the vanilla TAAU pass):
//    s_InputFinalColor            scene color at render resolution (HDR, pre-tonemap)
//    s_InputTAAHistory            previous output at display resolution
//    s_InputBufferMotionVectors   .zw = screen-space motion in UV units
//    DisplayResolution.xy         output size in pixels
//    RecipDisplayResolution.xy    1 / output size
//    RenderResolution.xy          input size in pixels
//    ResolutionRatiosAndFPEpsilon x = render/display, y = display/render
//    SubPixelJitterAndValidHistory xy = projection jitter (render pixels), z = history valid
//    TAAUpscalingParameters       x/y = clip box size moving/still, w = dilate motion vectors
// ============================================================================================

#ifndef GSR_EDGE_THRESHOLD
#define GSR_EDGE_THRESHOLD (8.0 / 255.0)
#endif
#ifndef GSR_EDGE_SHARPNESS
#define GSR_EDGE_SHARPNESS 2.0
#endif
#ifndef GSR_USE_EDGE_DIRECTION
#define GSR_USE_EDGE_DIRECTION 1
#endif
#ifndef GSR_TEMPORAL
#define GSR_TEMPORAL 1
#endif
#ifndef GSR_CURRENT_WEIGHT
#define GSR_CURRENT_WEIGHT 0.1
#endif
#ifndef GSR_CURRENT_WEIGHT_MOTION
#define GSR_CURRENT_WEIGHT_MOTION 0.25
#endif
#ifndef GSR_DEBUG_SPLIT
#define GSR_DEBUG_SPLIT 0
#endif
#ifndef GSR_BADGE
#define GSR_BADGE 0
#endif

// ---------------------------------------------------------------------------------------------
// HDR <-> perceptual space. SGSR is tuned for [0,1] LDR input (8/255 edge threshold, 23/255
// delta clamp) but Bedrock upscales the pre-tonemap HDR scene, so all filtering happens in an
// invertible Reinhard space and is converted back before writing.
// ---------------------------------------------------------------------------------------------
mediump vec3 gsrToPerceptual(highp vec3 c) {
    c = max(c, vec3(0.0));
    return c / (1.0 + max(c.r, max(c.g, c.b)));
}

highp vec3 gsrFromPerceptual(mediump vec3 c) {
    c = clamp(c, vec3(0.0), vec3(0.999));
    return c / (1.0 - max(c.r, max(c.g, c.b)));
}

highp ivec2 gsrMaxTexel;

mediump vec3 gsrFetch(highp ivec2 p) {
    return gsrToPerceptual(texelFetch(s_InputFinalColor, clamp(p, ivec2(0), gsrMaxTexel), 0).rgb);
}

// --------------------------------- Qualcomm SGSR1 core ---------------------------------------
float fastLanczos2(float x) {
    float wA = x - 4.0;
    float wB = x * wA - wA;
    wA *= wA;
    return wB * wA;
}

#if GSR_USE_EDGE_DIRECTION
vec2 weightY(float dx, float dy, float c, vec3 data) {
    float std = data.x;
    vec2 dir = data.yz;
    float edgeDis = ((dx * dir.y) + (dy * dir.x));
    float x = (((dx * dx) + (dy * dy)) + ((edgeDis * edgeDis) * ((clamp(((c * c) * std), 0.0, 1.0) * 0.7) + -1.0)));
    float w = fastLanczos2(x);
    return vec2(w, w * c);
}
#else
vec2 weightY(float dx, float dy, float c, float data) {
    float std = data;
    float x = ((dx * dx) + (dy * dy)) * 0.55 + clamp(abs(c) * std, 0.0, 1.0);
    float w = fastLanczos2(x);
    return vec2(w, w * c);
}
#endif

vec2 edgeDirection(vec4 left, vec4 right) {
    vec2 dir;
    float RxLz = (right.x + (-left.z));
    float RwLy = (right.w + (-left.y));
    vec2 delta;
    delta.x = (RxLz + RwLy);
    delta.y = (RxLz + (-RwLy));
    float lengthInv = inversesqrt((delta.x * delta.x + 3.075740e-05) + (delta.y * delta.y));
    dir.x = (delta.x * lengthInv);
    dir.y = (delta.y * lengthInv);
    return dir;
}

// The official shader reads its 12-tap footprint with four textureGather() calls on the green
// channel ("RGBA" operation mode). Bedrock's input may be point-sampled and may live in a
// sub-rectangle of a larger texture, so the same taps are fetched with texelFetch() instead.
// q is the sample position in texel space where texel centers sit on integer coordinates.
// Tap layout relative to b = floor(q) (the official left/right/upDown vectors):
//
//              (0,2)w (1,2)z            upDown.w upDown.z
//      (-1,1)x (0,1)y (1,1)x (2,1)y     left.x left.y right.x right.y
//      (-1,0)w (0,0)z (1,0)w (2,0)z     left.w left.z right.w right.z
//              (0,-1)x (1,-1)y          upDown.x upDown.y
//
// Returns the upscaled color in perceptual space. Also outputs the min/max/mean/variance of
// the footprint for the temporal pass.
mediump vec3 sgsrUpscale(highp vec2 q, out mediump vec3 nMin, out mediump vec3 nMax,
                         out mediump vec3 nMean, out mediump vec3 nVar) {
    highp vec2 bf = floor(q);
    highp ivec2 b = ivec2(bf);
    vec2 pl = vec2(q - bf);

    mediump vec3 c00 = gsrFetch(b);
    mediump vec3 c10 = gsrFetch(b + ivec2(1, 0));
    mediump vec3 c01 = gsrFetch(b + ivec2(0, 1));
    mediump vec3 c11 = gsrFetch(b + ivec2(1, 1));
    mediump vec3 cL1 = gsrFetch(b + ivec2(-1, 1));
    mediump vec3 cL0 = gsrFetch(b + ivec2(-1, 0));
    mediump vec3 cR1 = gsrFetch(b + ivec2(2, 1));
    mediump vec3 cR0 = gsrFetch(b + ivec2(2, 0));
    mediump vec3 cD0 = gsrFetch(b + ivec2(0, -1));
    mediump vec3 cD1 = gsrFetch(b + ivec2(1, -1));
    mediump vec3 cU1 = gsrFetch(b + ivec2(1, 2));
    mediump vec3 cU0 = gsrFetch(b + ivec2(0, 2));

    // neighbourhood statistics of the inner 2x2 plus its 8 edge neighbours
    mediump vec3 s1 = c00 + c10 + c01 + c11 + cL1 + cL0 + cR1 + cR0 + cD0 + cD1 + cU1 + cU0;
    mediump vec3 s2 = c00 * c00 + c10 * c10 + c01 * c01 + c11 * c11 + cL1 * cL1 + cL0 * cL0
                    + cR1 * cR1 + cR0 * cR0 + cD0 * cD0 + cD1 * cD1 + cU1 * cU1 + cU0 * cU0;
    nMean = s1 * (1.0 / 12.0);
    nVar = max(s2 * (1.0 / 12.0) - nMean * nMean, vec3(0.0));
    nMin = min(min(c00, c10), min(c01, c11));
    nMax = max(max(c00, c10), max(c01, c11));

    // bilinear base color (what textureLod() returns in the official shader)
    vec4 color;
    color.xyz = mix(mix(c00, c10, pl.x), mix(c01, c11, pl.x), pl.y);

    // green channel footprint == textureGather(ps0, coord, 1)
    vec4 left = vec4(cL1.g, c01.g, c00.g, cL0.g);
    vec4 right = vec4(c11.g, cR1.g, cR0.g, c10.g);
    vec4 upDown = vec4(cD0.g, cD1.g, cU1.g, cU0.g);
    const int mode = 1;

    float edgeVote = abs(left.z - left.y) + abs(color[mode] - left.y) + abs(color[mode] - left.z);
    if (edgeVote > GSR_EDGE_THRESHOLD) {
        float mean = (left.y + left.z + right.x + right.w) * 0.25;
        left = left - vec4(mean);
        right = right - vec4(mean);
        upDown = upDown - vec4(mean);
        color.w = color[mode] - mean;

        float sum = (((((abs(left.x) + abs(left.y)) + abs(left.z)) + abs(left.w)) + (((abs(right.x) + abs(right.y)) + abs(right.z)) + abs(right.w))) + (((abs(upDown.x) + abs(upDown.y)) + abs(upDown.z)) + abs(upDown.w)));
#if GSR_USE_EDGE_DIRECTION
        // sgsr1_shader_mobile_edge_direction.frag
        float sumMean = 1.014185e+01 / sum;
        float std = (sumMean * sumMean);
        vec3 data = vec3(std, edgeDirection(left, right));
#else
        // sgsr1_shader_mobile.frag
        float data = 2.181818 / sum;
#endif
        vec2 aWY = weightY(pl.x, pl.y + 1.0, upDown.x, data);
        aWY += weightY(pl.x - 1.0, pl.y + 1.0, upDown.y, data);
        aWY += weightY(pl.x - 1.0, pl.y - 2.0, upDown.z, data);
        aWY += weightY(pl.x, pl.y - 2.0, upDown.w, data);
        aWY += weightY(pl.x + 1.0, pl.y - 1.0, left.x, data);
        aWY += weightY(pl.x, pl.y - 1.0, left.y, data);
        aWY += weightY(pl.x, pl.y, left.z, data);
        aWY += weightY(pl.x + 1.0, pl.y, left.w, data);
        aWY += weightY(pl.x - 1.0, pl.y - 1.0, right.x, data);
        aWY += weightY(pl.x - 2.0, pl.y - 1.0, right.y, data);
        aWY += weightY(pl.x - 2.0, pl.y, right.z, data);
        aWY += weightY(pl.x - 1.0, pl.y, right.w, data);

        float finalY = aWY.y / aWY.x;
        float maxY = max(max(left.y, left.z), max(right.x, right.w));
        float minY = min(min(left.y, left.z), min(right.x, right.w));
        float deltaY = clamp(GSR_EDGE_SHARPNESS * finalY, minY, maxY) - color.w;

        // smooth high contrast input
        deltaY = clamp(deltaY, -23.0 / 255.0, 23.0 / 255.0);

        color.x = clamp((color.x + deltaY), 0.0, 1.0);
        color.y = clamp((color.y + deltaY), 0.0, 1.0);
        color.z = clamp((color.z + deltaY), 0.0, 1.0);
    }
    return color.xyz;
}

// ----------------------------------- temporal accumulation -----------------------------------
#if GSR_TEMPORAL
// 9-tap Catmull-Rom history fetch built from bilinear taps (same filter the vanilla TAAU uses).
highp vec3 gsrSampleHistory(highp vec2 pos) {
    highp vec2 texel = RecipDisplayResolution.xy;
    highp vec2 c1 = floor(pos - vec2(0.5)) + vec2(0.5);
    highp vec2 f = pos - c1;
    highp vec2 w0 = f * (-0.5 + f * (1.0 - 0.5 * f));
    highp vec2 w1 = 1.0 + f * f * (-2.5 + 1.5 * f);
    highp vec2 w2 = f * (0.5 + f * (2.0 - 1.5 * f));
    highp vec2 w3 = f * f * (-0.5 + 0.5 * f);
    highp vec2 w12 = w1 + w2;
    highp vec2 p0 = (c1 - vec2(1.0)) * texel;
    highp vec2 p12 = (c1 + w2 / w12) * texel;
    highp vec2 p3 = (c1 + vec2(2.0)) * texel;
    highp vec3 r = textureLod(s_InputTAAHistory, vec2(p0.x, p0.y), 0.0).rgb * (w0.x * w0.y)
                 + textureLod(s_InputTAAHistory, vec2(p12.x, p0.y), 0.0).rgb * (w12.x * w0.y)
                 + textureLod(s_InputTAAHistory, vec2(p3.x, p0.y), 0.0).rgb * (w3.x * w0.y)
                 + textureLod(s_InputTAAHistory, vec2(p0.x, p12.y), 0.0).rgb * (w0.x * w12.y)
                 + textureLod(s_InputTAAHistory, vec2(p12.x, p12.y), 0.0).rgb * (w12.x * w12.y)
                 + textureLod(s_InputTAAHistory, vec2(p3.x, p12.y), 0.0).rgb * (w3.x * w12.y)
                 + textureLod(s_InputTAAHistory, vec2(p0.x, p3.y), 0.0).rgb * (w0.x * w3.y)
                 + textureLod(s_InputTAAHistory, vec2(p12.x, p3.y), 0.0).rgb * (w12.x * w3.y)
                 + textureLod(s_InputTAAHistory, vec2(p3.x, p3.y), 0.0).rgb * (w3.x * w3.y);
    return max(r, vec3(0.0));
}

// clip p towards the centre of the box, keeps hue better than a plain clamp
mediump vec3 gsrClipToBox(mediump vec3 boxMin, mediump vec3 boxMax, mediump vec3 p) {
    mediump vec3 center = 0.5 * (boxMax + boxMin);
    mediump vec3 extents = 0.5 * (boxMax - boxMin) + vec3(1.0e-4);
    mediump vec3 v = p - center;
    mediump vec3 a = abs(v / extents);
    mediump float m = max(a.x, max(a.y, a.z));
    return m > 1.0 ? center + v / m : p;
}
#endif

#if GSR_BADGE
// 3x5 pixel font for "DIH GSR": 5 rows of 3 bits, top row in bits 14..12, left column = high bit.
int gsrGlyph(int index) {
    if (index == 0) return 27502; // D
    if (index == 1) return 29847; // I
    if (index == 2) return 23533; // H
    if (index == 4) return 14699; // G
    if (index == 5) return 14478; // S
    if (index == 6) return 27565; // R
    return 0;                     // space
}

// Small badge in the top-left corner: proof in game that this shader is the active upscaler.
mediump vec3 gsrDrawBadge(highp vec2 outPixel, mediump vec3 color) {
    highp float px = max(2.0, floor(DisplayResolution.y / 160.0)); // one font pixel, in screen pixels
    highp vec2 q = vec2(outPixel.x, DisplayResolution.y - outPixel.y) / px - vec2(3.0);
    if (q.x < -1.0 || q.x >= 28.0 || q.y < -1.0 || q.y >= 6.0) return color;
    color = mix(color, vec3(0.02), 0.65);
    int cx = int(floor(q.x));
    int cy = int(floor(q.y));
    if (cx < 0 || cy < 0 || cy >= 5) return color;
    int ch = cx / 4;
    int col = cx - ch * 4;
    if (ch >= 7 || col >= 3) return color;
    int bit = 14 - (cy * 3 + col);
    if (((gsrGlyph(ch) >> bit) & 1) == 1) color = ch < 3 ? vec3(0.62, 0.12, 0.10) : vec3(0.92);
    return color;
}
#endif

void main() {
    highp vec2 uv = GSR_UV.xy;
    highp vec2 outPixel = floor(DisplayResolution.xy * uv) + vec2(0.5);
    gsrMaxTexel = ivec2(RenderResolution.xy) - ivec2(1);

    // same mapping as the vanilla TAAU: output pixel -> render texel space, minus the
    // projection jitter so the upscaled image does not wobble from frame to frame
    highp vec2 jitter = vec2(SubPixelJitterAndValidHistory.x, -SubPixelJitterAndValidHistory.y);
    highp vec2 q = outPixel * ResolutionRatiosAndFPEpsilon.x - jitter - vec2(0.5);

    mediump vec3 nMin, nMax, nMean, nVar;
    mediump vec3 current = sgsrUpscale(q, nMin, nMax, nMean, nVar);
    mediump vec3 result = current;

#if GSR_TEMPORAL
    // motion vector of the nearest render texel, optionally dilated to the longest in 3x3
    highp ivec2 center = clamp(ivec2(floor(q + vec2(0.5))), ivec2(0), gsrMaxTexel);
    highp vec2 motion = texelFetch(s_InputBufferMotionVectors, center, 0).zw;
    if (TAAUpscalingParameters.w != 0.0) {
        for (int y = -1; y <= 1; y++) {
            for (int x = -1; x <= 1; x++) {
                highp vec2 m = texelFetch(s_InputBufferMotionVectors,
                                          clamp(center + ivec2(x, y), ivec2(0), gsrMaxTexel), 0).zw;
                motion = dot(m, m) > dot(motion, motion) ? m : motion;
            }
        }
    }
    highp vec2 motionPx = motion * RenderResolution.xy;
    highp float moving = smoothstep(0.0, 1.0, length(motionPx));

    highp vec2 historyPos = clamp(outPixel - motionPx * ResolutionRatiosAndFPEpsilon.y,
                                  vec2(0.0), DisplayResolution.xy - vec2(1.0));
    mediump vec3 history = gsrToPerceptual(gsrSampleHistory(historyPos));

    // variance clip box, sized like the vanilla TAAU (still vs moving gamma from the game)
    mediump float gamma = mix(TAAUpscalingParameters.y, TAAUpscalingParameters.x, moving);
    mediump vec3 sigma = sqrt(nVar);
    mediump vec3 boxMin = min(nMean - sigma * gamma, min(nMin, current));
    mediump vec3 boxMax = max(nMean + sigma * gamma, max(nMax, current));
    history = gsrClipToBox(boxMin, boxMax, history);

    mediump float currentWeight = SubPixelJitterAndValidHistory.z != 0.0
        ? mix(GSR_CURRENT_WEIGHT, GSR_CURRENT_WEIGHT_MOTION, moving)
        : 1.0;
    result = mix(history, current, currentWeight);
#endif

#if GSR_DEBUG_SPLIT
    // left half: plain bilinear upscale, right half: GSR. Thin line marks the split.
    if (uv.x < 0.5) {
        highp vec2 bq = outPixel * ResolutionRatiosAndFPEpsilon.x - jitter - vec2(0.5);
        highp vec2 bb = floor(bq);
        highp ivec2 bi = ivec2(bb);
        vec2 bfrac = vec2(bq - bb);
        result = mix(mix(gsrFetch(bi), gsrFetch(bi + ivec2(1, 0)), bfrac.x),
                     mix(gsrFetch(bi + ivec2(0, 1)), gsrFetch(bi + ivec2(1, 1)), bfrac.x), bfrac.y);
    }
    if (abs(outPixel.x - DisplayResolution.x * 0.5) < 1.0) {
        result = vec3(0.5, 0.0, 0.0);
    }
#endif

#if GSR_BADGE
    result = gsrDrawBadge(outPixel, result);
#endif

    GSR_OUT = vec4(gsrFromPerceptual(result), 0.0);
}
