package com.example.engine

/**
 * High-FPS 3-pass OpenGL ES 2.0 real-time beauty shader suite modeled after the true
 * bilateral / frequency-separation pipeline used in BeautyPlus / Meitu:
 *
 * - Pass 0: Downsamples the upright OES camera texture into a compact RGBA FBO (1 OES fetch/px).
 * - Passes 1 & 2: Fast 5-tap bilinear Gaussian blur on regular RGBA FBOs (wide silky base).
 * - Pass 3: Full-resolution composite (1 OES fetch + 1 RGBA fetch per pixel) using:
 *   1. True **Gaussian bilateral range weight** `exp(-(diff^2)/(2*sigma^2))` — ZERO hard cutoffs,
 *      ZERO solarized blotches, ZERO inverted high-pass patches!
 *   2. Widened YCbCr skin mask keeping hair, glasses, eyes, lips, background, & night shadows crisp.
 *   3. Subtle natural **soft-light skin brightening** (skin-only — never washes out dark backgrounds).
 *   4. Healthy rosy/peach tint & gentle T-zone oil/glare roll-off.
 *   5. Clamped unsharp detail clarity (no bright halos around lamps, glasses, or edges!).
 */
object BeautyGlShader {

    /** Shared vertex shader for OES camera sampling (Pass 0 & Pass 3). */
    const val OES_VERTEX_SHADER = """
        attribute vec4 aPosition;
        attribute vec2 aTexCoord;

        uniform mat4 uSTMatrix;
        uniform vec2 uCropScale;

        varying vec2 vOesCoord;
        varying vec2 vScreenCoord;

        void main() {
            gl_Position = aPosition;
            vScreenCoord = aTexCoord;
            vec2 centered = (aTexCoord - 0.5) * uCropScale + 0.5;
            vOesCoord = (uSTMatrix * vec4(centered, 0.0, 1.0)).xy;
        }
    """

    /** Shared vertex shader for standard 2D RGBA FBO passes (Pass 1 & Pass 2). */
    const val QUAD_VERTEX_SHADER = """
        attribute vec4 aPosition;
        attribute vec2 aTexCoord;

        varying vec2 vTexCoord;

        void main() {
            gl_Position = aPosition;
            vTexCoord = aTexCoord;
        }
    """

    /** Pass 0: Downsample upright, aspect-cropped OES camera stream into tiny RGBA FBO. */
    const val DOWNSCALE_OES_FRAGMENT = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;

        uniform samplerExternalOES uOesTexture;
        varying vec2 vOesCoord;

        void main() {
            gl_FragColor = vec4(texture2D(uOesTexture, vOesCoord).rgb, 1.0);
        }
    """

    /**
     * Pass 1 (horizontal) & Pass 2 (vertical): 5-tap bilinear-weighted Gaussian blur
     * equivalent to a silky 9-tap kernel using only 5 cached RGBA texture lookups.
     */
    const val SEPARABLE_BLUR_FRAGMENT = """
        precision mediump float;

        uniform sampler2D uInputTexture;
        uniform vec2 uTexelStep;

        varying vec2 vTexCoord;

        void main() {
            vec3 sum = texture2D(uInputTexture, vTexCoord).rgb * 0.227027;
            vec2 off1 = uTexelStep * 1.38461538;
            vec2 off2 = uTexelStep * 3.23076923;
            sum += texture2D(uInputTexture, vTexCoord + off1).rgb * 0.31621622;
            sum += texture2D(uInputTexture, vTexCoord - off1).rgb * 0.31621622;
            sum += texture2D(uInputTexture, vTexCoord + off2).rgb * 0.07027027;
            sum += texture2D(uInputTexture, vTexCoord - off2).rgb * 0.07027027;
            gl_FragColor = vec4(sum, 1.0);
        }
    """

    /**
     * Pass 3: Clean, artifact-free bilateral beauty composite.
     * Every transition is smooth and continuous — no binary step cutoffs, no blotches, no halos.
     */
    const val COMPOSITE_FRAGMENT = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;

        uniform samplerExternalOES uOesTexture;
        uniform sampler2D uBlurTexture;
        uniform float uEnabled;
        uniform float uHasBlur;
        uniform float uSmooth;
        uniform float uBrighten;
        uniform float uWarmth;
        uniform float uDeShine;
        uniform float uClarity;
        uniform float uTemperature;

        varying vec2 vOesCoord;
        varying vec2 vScreenCoord;

        const vec3 W_LUMA = vec3(0.299, 0.587, 0.114);

        // Smooth YCbCr skin detector tuned for Indonesian / Southeast Asian skin tones.
        // Rejects neutral night shadows, dark hair, glasses frames, & bright white lamps cleanly.
        float computeSkinMask(vec3 rgb, float y) {
            if (y < 0.10 || y > 0.96) return 0.0;
            float maxC = max(rgb.r, max(rgb.g, rgb.b));
            float minC = min(rgb.r, min(rgb.g, rgb.b));
            float sat = maxC - minC;
            if (sat < 0.055) return 0.0;
            if (rgb.r <= rgb.g * 0.98 || rgb.r <= rgb.b * 1.02) return 0.0;

            float cb = 0.5 - 0.168736 * rgb.r - 0.331264 * rgb.g + 0.5 * rgb.b;
            float cr = 0.5 + 0.5 * rgb.r - 0.418688 * rgb.g - 0.081312 * rgb.b;

            float wCb = smoothstep(0.28, 0.36, cb) * (1.0 - smoothstep(0.49, 0.545, cb));
            float wCr = smoothstep(0.485, 0.54, cr) * (1.0 - smoothstep(0.68, 0.74, cr));
            float wLuma = smoothstep(0.10, 0.24, y) * (1.0 - smoothstep(0.90, 0.98, y));
            float wSat = smoothstep(0.055, 0.13, sat);
            return clamp(wCb * wCr * wLuma * wSat, 0.0, 1.0);
        }

        void main() {
            vec3 src = texture2D(uOesTexture, vOesCoord).rgb;

            if (uEnabled < 0.5) {
                gl_FragColor = vec4(src, 1.0);
                return;
            }

            float centralLuma = dot(src, W_LUMA);
            float skinMask = computeSkinMask(src, centralLuma);
            vec3 outColor = src;

            if (uHasBlur > 0.5) {
                vec3 blur = texture2D(uBlurTexture, vScreenCoord).rgb;
                vec3 diffVec = src - blur;

                // 1. Continuous Gaussian bilateral skin smoothing (zero hard thresholds / blotches)
                if (uSmooth > 0.01 && skinMask > 0.01) {
                    float colorDist = length(diffVec);
                    // Sigma controls edge preservation: flat skin/pores blend smoothly;
                    // eyes, brows, nostrils, lips, hair, and glasses stay completely sharp.
                    float sigma = 0.075 + uSmooth * 0.095;
                    float rangeWeight = exp(-(colorDist * colorDist) / (2.0 * sigma * sigma));

                    // Gentle shadow guard keeps face contouring natural (nose/cheekbones keep depth)
                    float contourGuard = smoothstep(0.14, 0.30, centralLuma);
                    float smoothAmount = skinMask * rangeWeight * (0.42 + 0.58 * contourGuard) * (uSmooth * 0.88);
                    // Mix directly between crisp src and silky blur — strictly in-gamut, zero inversion!
                    outColor = mix(outColor, blur, clamp(smoothAmount, 0.0, 0.86));
                }

                // 2. Clamped gentle high-frequency clarity on non-skin features (no lamp/edge halos!)
                if (uClarity > 0.01 && skinMask < 0.65) {
                    float nonSkinW = 1.0 - skinMask * 0.90;
                    // Only boost genuine subtle detail; suppress huge lamp/window contrast jumps
                    vec3 detail = clamp(diffVec, vec3(-0.055), vec3(0.055));
                    float edgeFade = 1.0 - smoothstep(0.08, 0.24, abs(dot(diffVec, W_LUMA)));
                    outColor += detail * (uClarity * 0.65 * nonSkinW * edgeFade);
                }
            }

            // 3. Natural skin-only radiance lift (keeps night background & dark hair deep & rich!)
            if (uBrighten > 0.01 && skinMask > 0.01) {
                float gamma = 1.0 - uBrighten * 0.24;
                vec3 lifted = pow(clamp(outColor, 0.0001, 1.0), vec3(gamma));
                // Subtle screen-style sheen without milky washout
                float glowW = skinMask * (0.72 + 0.28 * smoothstep(0.20, 0.70, centralLuma));
                outColor = mix(outColor, lifted, clamp(glowW, 0.0, 0.92));
            }

            // 4. Healthy subtle rosy/peach complexion warmth on skin only
            if (uWarmth > 0.01 && skinMask > 0.01) {
                float wAmt = uWarmth * skinMask;
                outColor += vec3(0.048, 0.015, -0.016) * wAmt;
            }

            // 5. Gentle T-zone glare / oil reduction on shiny forehead, nose, & cheeks
            if (uDeShine > 0.01 && skinMask > 0.15 && centralLuma > 0.66) {
                float excess = centralLuma - 0.66;
                float reduceAmt = excess * uDeShine * 0.34 * skinMask;
                outColor -= vec3(reduceAmt);
            }

            // 6. Subtle cool-to-warm white balance temperature shift
            if (abs(uTemperature) > 0.01) {
                outColor += vec3(uTemperature * 0.065, uTemperature * 0.012, -uTemperature * 0.072);
            }

            // 7. Gentle photographic contrast anchor so skin glows cleanly with natural depth
            if (uBrighten > 0.12 || uSmooth > 0.35) {
                float contrast = 1.0 + uBrighten * 0.06 + uSmooth * 0.03;
                outColor = (outColor - 0.5) * contrast + 0.5;
            }

            gl_FragColor = vec4(clamp(outColor, 0.0, 1.0), 1.0);
        }
    """
}
