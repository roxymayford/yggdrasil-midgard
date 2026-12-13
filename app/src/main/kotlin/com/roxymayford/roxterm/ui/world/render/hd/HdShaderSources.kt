package com.roxymayford.roxterm.ui.world.render.hd

/**
 * Sumber program AGSL (Android Graphics Shading Language, API 33+ / Skia SkSL) untuk efek HD Shader.
 *
 * Seluruh shader mengembalikan warna **premultiplied alpha** (`half4(rgb * alpha, alpha)`)
 * sesuai spesifikasi Skia `RuntimeShader` dan hanya memakai uniform skalar/vektor ringan
 * agar berjalan stabil 60 fps di GPU mobile.
 */
object HdShaderSources {

    /**
     * Pass 1: Time-of-day cinematic color grading + subtle smooth radial vignette.
     */
    const val COLOR_GRADE_VIGNETTE_AGSL: String = """
        uniform float2 iResolution;
        uniform float3 iGradeColor;
        uniform float iGradeAlpha;
        uniform float iVignetteStrength;

        half4 main(float2 fragCoord) {
            float2 uv = fragCoord / max(iResolution, float2(1.0, 1.0));
            float2 centered = (uv - float2(0.5, 0.5)) * float2(1.12, 1.04);
            float dist = length(centered);
            float vig = smoothstep(0.36, 0.92, dist) * iVignetteStrength;

            // Gabungkan tint atmosfer sinematik lembut dengan penggelapan tepi vignette.
            float verticalBias = mix(0.85, 1.15, 1.0 - uv.y);
            float tintA = clamp(iGradeAlpha * verticalBias, 0.0, 0.28);
            float3 tintRgb = iGradeColor * tintA;
            float3 vigRgb = float3(0.03, 0.02, 0.06) * vig;

            float outA = clamp(tintA + vig * (1.0 - tintA), 0.0, 0.42);
            float3 outRgb = tintRgb * (1.0 - vig) + vigRgb;
            return half4(outRgb, outA);
        }
    """

    /**
     * Pass 2: Volumetric sun/moon god rays memancar dari titik matahari/bulan menembus langit & Yggdrasil.
     */
    const val GOD_RAYS_AGSL: String = """
        uniform float2 iResolution;
        uniform float2 iLightPos;
        uniform float3 iRayColor;
        uniform float iTime;
        uniform float iIntensity;
        uniform float iPulseScale;

        half4 main(float2 fragCoord) {
            float2 rel = fragCoord - iLightPos;
            float minDim = max(min(iResolution.x, iResolution.y), 1.0);
            float distNorm = length(rel) / (minDim * 1.45);
            if (distNorm > 1.35) {
                return half4(0.0);
            }

            float angle = atan(rel.y, rel.x);
            float drift = iTime * 0.18 * iPulseScale;
            float shaft1 = sin(angle * 7.0 + drift) * 0.5 + 0.5;
            float shaft2 = sin(angle * 13.0 - drift * 1.35 + 1.2) * 0.5 + 0.5;
            float shaft3 = sin(angle * 21.0 + drift * 0.65) * 0.5 + 0.5;
            float shafts = pow(clamp(shaft1 * 0.52 + shaft2 * 0.34 + shaft3 * 0.24, 0.0, 1.0), 2.1);

            // Arahkan berkas cahaya utama ke bawah/diagonal agar terasa seperti sinar matahari menembus awan.
            float downwardMask = smoothstep(-0.35, 0.55, sin(angle));
            float radialFalloff = exp(-distNorm * 2.15) * smoothstep(0.02, 0.14, distNorm);
            float verticalFade = 1.0 - smoothstep(0.68, 1.0, fragCoord.y / max(iResolution.y, 1.0));

            float alpha = shafts * downwardMask * radialFalloff * verticalFade * iIntensity;
            alpha = clamp(alpha, 0.0, 0.42);
            return half4(iRayColor * alpha, alpha);
        }
    """

    /**
     * Pass 3 (Ultra): Atmospheric parallax depth haze di antara latar parallax & dunia tile depan.
     */
    const val ATMOSPHERIC_HAZE_AGSL: String = """
        uniform float2 iResolution;
        uniform float3 iHazeColor;
        uniform float iTime;
        uniform float iDensity;
        uniform float iPulseScale;

        half4 main(float2 fragCoord) {
            float2 uv = fragCoord / max(iResolution, float2(1.0, 1.0));
            // Kabut jarak jauh paling terasa di pita horizon menengah-bawah.
            float band = smoothstep(0.16, 0.56, uv.y) * (1.0 - smoothstep(0.76, 1.0, uv.y));
            float waveA = sin(uv.x * 7.5 + iTime * 0.35 * iPulseScale) * 0.5 + 0.5;
            float waveB = sin(uv.x * 15.0 - iTime * 0.22 * iPulseScale + uv.y * 5.0) * 0.5 + 0.5;
            float wisps = mix(0.72, 1.15, waveA * 0.6 + waveB * 0.4);
            float alpha = clamp(band * wisps * iDensity, 0.0, 0.34);
            return half4(iHazeColor * alpha, alpha);
        }
    """

    /**
     * Pass 4 (Ultra, API 33+): Heat shimmer gelombang panas naik di zona Neraka & atas kolam lava.
     */
    const val HEAT_SHIMMER_AGSL: String = """
        uniform float2 iResolution;
        uniform float4 iRegionRect;
        uniform float iTime;
        uniform float iIntensity;
        uniform float iPulseScale;

        half4 main(float2 fragCoord) {
            if (fragCoord.x < iRegionRect.x || fragCoord.x > iRegionRect.z ||
                fragCoord.y < iRegionRect.y || fragCoord.y > iRegionRect.w) {
                return half4(0.0);
            }
            float w = max(iRegionRect.z - iRegionRect.x, 1.0);
            float h = max(iRegionRect.w - iRegionRect.y, 1.0);
            float2 localUv = float2((fragCoord.x - iRegionRect.x) / w, (fragCoord.y - iRegionRect.y) / h);

            float t = iTime * (1.75 * iPulseScale);
            float wave1 = sin(localUv.y * 28.0 + t * 2.2 + sin(localUv.x * 14.0 - t) * 1.4);
            float wave2 = sin(localUv.y * 46.0 + t * 3.1 - localUv.x * 19.0);
            float ridge = pow(clamp((wave1 * 0.6 + wave2 * 0.4) * 0.5 + 0.5, 0.0, 1.0), 3.0);

            // Paling kuat dekat permukaan panas di bagian bawah & memudar lembut ke tepi kiri/kanan/atas.
            float edgeX = smoothstep(0.0, 0.14, localUv.x) * (1.0 - smoothstep(0.86, 1.0, localUv.x));
            float edgeY = smoothstep(0.0, 0.25, localUv.y) * (1.0 - smoothstep(0.88, 1.0, localUv.y));
            float heatBias = mix(0.35, 1.0, localUv.y);
            float alpha = clamp(ridge * edgeX * edgeY * heatBias * iIntensity, 0.0, 0.26);

            float3 shimmerColor = mix(float3(1.0, 0.42, 0.14), float3(1.0, 0.82, 0.48), ridge);
            return half4(shimmerColor * alpha, alpha);
        }
    """

    /**
     * Pass 5 (Ultra, API 33+): Dynamic 2D rim-light tepi siluet karakter yang mengikuti arah cahaya obor/matahari.
     */
    const val RIM_LIGHT_AGSL: String = """
        uniform float2 iCenter;
        uniform float2 iRadius;
        uniform float2 iLightDir;
        uniform float3 iRimColor;
        uniform float iIntensity;

        half4 main(float2 fragCoord) {
            float2 safeRadius = max(iRadius, float2(1.0, 1.0));
            float2 p = (fragCoord - iCenter) / safeRadius;
            float r = length(p);
            if (r > 1.35 || r < 0.35) {
                return half4(0.0);
            }
            float2 n = p / max(r, 0.001);
            float facing = clamp(dot(n, iLightDir), 0.0, 1.0);
            // Cincin tipis elips yang hanya menyala di sisi menghadap sumber cahaya.
            float ring = smoothstep(0.45, 0.90, r) * (1.0 - smoothstep(0.92, 1.32, r));
            float rimArc = pow(facing, 1.45) * ring;
            float alpha = clamp(rimArc * iIntensity, 0.0, 0.55);
            return half4(iRimColor * alpha, alpha);
        }
    """

    /**
     * Pass 6 (MAX, API 33+): Distorsi UV optik sungguhan (`RenderEffect.createRuntimeShaderEffect`)
     * yang membengkokkan koordinat piksel asli di atas kolam lava & zona Neraka, serta riak lembut
     * pada permukaan lantai basah / awan.
     */
    const val TRUE_UV_DISTORTION_AGSL: String = """
        uniform shader iContent;
        uniform float2 iResolution;
        uniform float4 iHellRect;
        uniform float4 iLavaRect;
        uniform float4 iWetStripRect;
        uniform float iTime;
        uniform float iWetness;
        uniform float iPulseScale;

        half4 main(float2 fragCoord) {
            float2 offset = float2(0.0, 0.0);
            float t = iTime * max(iPulseScale, 0.0);

            // 1. Distorsi refraktif kuat di atas kolam lava Neraka.
            if (fragCoord.x >= iLavaRect.x && fragCoord.x <= iLavaRect.z &&
                fragCoord.y >= iLavaRect.y && fragCoord.y <= iLavaRect.w) {
                float w = max(iLavaRect.z - iLavaRect.x, 1.0);
                float h = max(iLavaRect.w - iLavaRect.y, 1.0);
                float2 uv = float2((fragCoord.x - iLavaRect.x) / w, (fragCoord.y - iLavaRect.y) / h);
                float maskX = smoothstep(0.0, 0.16, uv.x) * (1.0 - smoothstep(0.84, 1.0, uv.x));
                float maskY = smoothstep(0.0, 0.25, uv.y) * (1.0 - smoothstep(0.92, 1.0, uv.y));
                float heatBias = mix(0.35, 1.0, uv.y);
                float waveX = sin(fragCoord.y * 0.11 + t * 5.2 + sin(fragCoord.x * 0.05 - t * 2.1) * 1.6);
                float waveY = cos(fragCoord.x * 0.08 - t * 3.8 + fragCoord.y * 0.06);
                offset += float2(waveX * 3.8, waveY * 1.4) * maskX * maskY * heatBias;
            }

            // 2. Gelombang panas latar lembut di seluruh bagian bawah zona Neraka.
            if (fragCoord.x >= iHellRect.x && fragCoord.x <= iHellRect.z &&
                fragCoord.y >= iHellRect.y && fragCoord.y <= iHellRect.w) {
                float w = max(iHellRect.z - iHellRect.x, 1.0);
                float h = max(iHellRect.w - iHellRect.y, 1.0);
                float2 uv = float2((fragCoord.x - iHellRect.x) / w, (fragCoord.y - iHellRect.y) / h);
                float edge = smoothstep(0.0, 0.20, uv.y) * (1.0 - smoothstep(0.88, 1.0, uv.x));
                float drift = sin(fragCoord.y * 0.075 + t * 3.4 + fragCoord.x * 0.02);
                offset.x += drift * 1.45 * edge * uv.y;
            }

            // 3. Riak halus pada refleksi lantai basah Bumi saat hujan.
            if (iWetness > 0.05 &&
                fragCoord.x >= iWetStripRect.x && fragCoord.x <= iWetStripRect.z &&
                fragCoord.y >= iWetStripRect.y && fragCoord.y <= iWetStripRect.w) {
                float ripple = sin(fragCoord.x * 0.18 + t * 4.5) * cos(fragCoord.y * 0.24 - t * 3.1);
                offset.x += ripple * 1.35 * iWetness;
            }

            float2 sampleCoord = clamp(fragCoord + offset, float2(0.0, 0.0), max(iResolution - float2(1.0, 1.0), float2(1.0, 1.0)));
            return iContent.eval(sampleCoord);
        }
    """

    /**
     * Pass 7 (MAX, API 33+): Ekstraksi piksel HDR bercahaya tinggi sebelum di-blur oleh GPU `RenderEffect`
     * untuk membentuk Bloom HDR asli.
     */
    const val HDR_BLOOM_THRESHOLD_AGSL: String = """
        uniform shader iContent;
        uniform float iThreshold;
        uniform float iBloomIntensity;

        half4 main(float2 fragCoord) {
            half4 col = iContent.eval(fragCoord);
            float a = max(float(col.a), 0.0001);
            float3 rgb = float3(col.rgb) / a;
            float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
            float softKnee = smoothstep(iThreshold, iThreshold + 0.24, luma);
            float3 bloomRgb = rgb * softKnee * iBloomIntensity * float(col.a);
            return half4(bloomRgb, softKnee * float(col.a));
        }
    """

    /**
     * Pass 8 (MAX, API 33+): Pencahayaan per-pixel berbasis Normal Map prosedural (Sobel + bevel)
     * terhadap arah Matahari/Bulan dan 2 obor/lentera terdekat.
     */
    const val NORMAL_MAP_LIT_SPRITE_AGSL: String = """
        uniform shader iAlbedo;
        uniform shader iNormal;
        uniform float3 iAmbientColor;
        uniform float3 iSunDir;
        uniform float3 iSunColor;
        uniform float3 iLight1Pos;
        uniform float3 iLight1Color;
        uniform float iLight1Radius;
        uniform float3 iLight2Pos;
        uniform float3 iLight2Color;
        uniform float iLight2Radius;
        uniform float iFlipNormalX;

        half4 main(float2 fragCoord) {
            half4 albedo = iAlbedo.eval(fragCoord);
            if (albedo.a <= 0.01) {
                return half4(0.0);
            }
            half4 normTex = iNormal.eval(fragCoord);
            float3 n = float3(normTex.rgb) * 2.0 - 1.0;
            n.x *= iFlipNormalX;
            float nLen = max(length(n), 0.001);
            n /= nLen;

            // Cahaya arah utama (Matahari/Bulan/Zona).
            float3 sunL = normalize(iSunDir);
            float sunNdotL = clamp(dot(n, sunL), 0.0, 1.0);
            float3 lighting = iAmbientColor + iSunColor * (0.28 + 0.72 * sunNdotL);

            // Titik cahaya dinamis 1 (obor terdekat #1).
            if (iLight1Radius > 1.0) {
                float3 d1 = float3(iLight1Pos.x - fragCoord.x, iLight1Pos.y - fragCoord.y, iLight1Pos.z);
                float dist1 = length(d1);
                if (dist1 < iLight1Radius) {
                    float att1 = pow(clamp(1.0 - dist1 / iLight1Radius, 0.0, 1.0), 1.65);
                    float3 l1 = d1 / max(dist1, 0.001);
                    float diff1 = clamp(dot(n, l1), 0.0, 1.0);
                    float3 h1 = normalize(l1 + float3(0.0, 0.0, 1.0));
                    float spec1 = pow(clamp(dot(n, h1), 0.0, 1.0), 14.0) * 0.24;
                    lighting += iLight1Color * (diff1 * 0.85 + spec1) * att1;
                }
            }

            // Titik cahaya dinamis 2 (obor terdekat #2).
            if (iLight2Radius > 1.0) {
                float3 d2 = float3(iLight2Pos.x - fragCoord.x, iLight2Pos.y - fragCoord.y, iLight2Pos.z);
                float dist2 = length(d2);
                if (dist2 < iLight2Radius) {
                    float att2 = pow(clamp(1.0 - dist2 / iLight2Radius, 0.0, 1.0), 1.65);
                    float3 l2 = d2 / max(dist2, 0.001);
                    float diff2 = clamp(dot(n, l2), 0.0, 1.0);
                    float3 h2 = normalize(l2 + float3(0.0, 0.0, 1.0));
                    float spec2 = pow(clamp(dot(n, h2), 0.0, 1.0), 14.0) * 0.20;
                    lighting += iLight2Color * (diff2 * 0.75 + spec2) * att2;
                }
            }

            float3 litRgb = clamp(float3(albedo.rgb) * lighting, float3(0.0), float3(albedo.a * 1.35));
            return half4(litRgb, albedo.a);
        }
    """

    /**
     * Pass 9 (EXTREME & MAX, API 33+): Shader post-process terpadu nol-glitch dalam 1 pass akhir:
     * - Guard batas viewport (`fragCoord` di luar `[0, iResolution)` mengembalikan transparan agar tidak
     *   pernah merembes/menarik garis vertikal ke status bar, banner, maupun navigation bar).
     * - Distorsi UV optik terpadu (kolam lava, gelombang panas Neraka, dan riak lantai basah Bumi)
     *   sehingga menghemat 1 pass offscreen penuh sekaligus ikut membengkokkan pendaran bloom di atas lava.
     * - Opsional HDR Bloom 1-pass dual-ring 8-tap (aktif pada mode `EXTREME` saat `iInlineBloomStrength > 0`).
     * - Edge Chromatic Aberration (0px di tengah layar agar pixel art tetap tajam), Color Grading,
     *   radial Vignette, dan Film Grain halus.
     */
    const val CINEMATIC_POST_PROCESS_AGSL: String = """
        uniform shader iContent;
        uniform float2 iResolution;
        uniform float4 iHellRect;
        uniform float4 iLavaRect;
        uniform float4 iWetStripRect;
        uniform float iWetness;
        uniform float iPulseScale;
        uniform float iInlineBloomStrength;
        uniform float3 iGradeColor;
        uniform float iGradeAlpha;
        uniform float iVignetteStrength;
        uniform float iChromaticPx;
        uniform float iGrainStrength;
        uniform float iTime;

        float hash12(float2 p) {
            float3 p3 = fract(float3(p.xyx) * 0.1031);
            p3 += dot(p3, p3.yzx + 33.33);
            return fract((p3.x + p3.y) * p3.z);
        }

        float4 extractBright(half4 s) {
            float a = float(s.a);
            if (a <= 0.01) {
                return float4(0.0);
            }
            float3 straight = float3(s.rgb) / max(a, 0.001);
            float luma = dot(straight, float3(0.2126, 0.7152, 0.0722));
            float knee = smoothstep(0.70, 0.96, luma);
            return float4(straight * (knee * a), knee * a);
        }

        half4 main(float2 fragCoord) {
            float2 safeRes = max(iResolution, float2(1.0, 1.0));
            if (fragCoord.x < 0.0 || fragCoord.y < 0.0 ||
                fragCoord.x >= safeRes.x || fragCoord.y >= safeRes.y) {
                return half4(0.0);
            }

            float2 maxCoord = max(safeRes - float2(1.0), float2(1.0));
            float2 uv = fragCoord / safeRes;
            float2 centered = (uv - float2(0.5, 0.5)) * float2(1.12, 1.04);
            float dist = length(centered);

            // 1. Distorsi UV optik terpadu (kolam lava, zona Neraka, dan lantai basah Bumi).
            float2 uvOffset = float2(0.0, 0.0);
            float t = iTime * max(iPulseScale, 0.0);
            if (fragCoord.x >= iLavaRect.x && fragCoord.x <= iLavaRect.z &&
                fragCoord.y >= iLavaRect.y && fragCoord.y <= iLavaRect.w) {
                float lw = max(iLavaRect.z - iLavaRect.x, 1.0);
                float lh = max(iLavaRect.w - iLavaRect.y, 1.0);
                float2 luv = float2((fragCoord.x - iLavaRect.x) / lw, (fragCoord.y - iLavaRect.y) / lh);
                float maskX = smoothstep(0.0, 0.16, luv.x) * (1.0 - smoothstep(0.84, 1.0, luv.x));
                float maskY = smoothstep(0.0, 0.25, luv.y) * (1.0 - smoothstep(0.92, 1.0, luv.y));
                float heatBias = mix(0.35, 1.0, luv.y);
                float waveX = sin(fragCoord.y * 0.11 + t * 5.2 + sin(fragCoord.x * 0.05 - t * 2.1) * 1.6);
                float waveY = cos(fragCoord.x * 0.08 - t * 3.8 + fragCoord.y * 0.06);
                uvOffset += float2(waveX * 3.6, waveY * 1.3) * maskX * maskY * heatBias;
            }
            if (fragCoord.x >= iHellRect.x && fragCoord.x <= iHellRect.z &&
                fragCoord.y >= iHellRect.y && fragCoord.y <= iHellRect.w) {
                float hw = max(iHellRect.z - iHellRect.x, 1.0);
                float hh = max(iHellRect.w - iHellRect.y, 1.0);
                float2 huv = float2((fragCoord.x - iHellRect.x) / hw, (fragCoord.y - iHellRect.y) / hh);
                float edge = smoothstep(0.0, 0.20, huv.y) * (1.0 - smoothstep(0.88, 1.0, huv.x));
                float drift = sin(fragCoord.y * 0.075 + t * 3.4 + fragCoord.x * 0.02);
                uvOffset.x += drift * 1.35 * edge * huv.y;
            }
            if (iWetness > 0.05 &&
                fragCoord.x >= iWetStripRect.x && fragCoord.x <= iWetStripRect.z &&
                fragCoord.y >= iWetStripRect.y && fragCoord.y <= iWetStripRect.w) {
                float ripple = sin(fragCoord.x * 0.18 + t * 4.5) * cos(fragCoord.y * 0.24 - t * 3.1);
                uvOffset.x += ripple * 1.35 * iWetness;
            }

            float2 sampleCoord = clamp(fragCoord + uvOffset, float2(0.0), maxCoord);
            half4 base = iContent.eval(sampleCoord);
            float3 rgb = float3(base.rgb);
            float outA = float(base.a);

            // 2. Chromatic Aberration tipis khusus tepi layar (0 di area tengah).
            if (iChromaticPx > 0.05 && outA > 0.01) {
                float edgeFactor = smoothstep(0.32, 0.90, dist);
                float2 dir = (uv - float2(0.5, 0.5)) * (iChromaticPx * edgeFactor * 2.0);
                float2 cR = clamp(sampleCoord + dir, float2(0.0), maxCoord);
                float2 cB = clamp(sampleCoord - dir, float2(0.0), maxCoord);
                rgb.r = float(iContent.eval(cR).r);
                rgb.b = float(iContent.eval(cB).b);
            }

            // 3. Opsional HDR Bloom 1-pass dual-ring 8-tap (khusus mode EXTREME, 0 untuk MAX).
            if (iInlineBloomStrength > 0.005) {
                float4 bSum = float4(0.0);
                bSum += extractBright(iContent.eval(clamp(sampleCoord + float2(3.5, 0.0), float2(0.0), maxCoord))) * 0.16;
                bSum += extractBright(iContent.eval(clamp(sampleCoord + float2(-3.5, 0.0), float2(0.0), maxCoord))) * 0.16;
                bSum += extractBright(iContent.eval(clamp(sampleCoord + float2(0.0, 3.5), float2(0.0), maxCoord))) * 0.16;
                bSum += extractBright(iContent.eval(clamp(sampleCoord + float2(0.0, -3.5), float2(0.0), maxCoord))) * 0.16;
                bSum += extractBright(iContent.eval(clamp(sampleCoord + float2(5.5, 5.5), float2(0.0), maxCoord))) * 0.09;
                bSum += extractBright(iContent.eval(clamp(sampleCoord + float2(-5.5, 5.5), float2(0.0), maxCoord))) * 0.09;
                bSum += extractBright(iContent.eval(clamp(sampleCoord + float2(5.5, -5.5), float2(0.0), maxCoord))) * 0.09;
                bSum += extractBright(iContent.eval(clamp(sampleCoord + float2(-5.5, -5.5), float2(0.0), maxCoord))) * 0.09;
                rgb += bSum.rgb * iInlineBloomStrength;
                outA = clamp(outA + bSum.a * iInlineBloomStrength * 0.55, 0.0, 1.0);
            }

            // 4. Time-of-day cinematic color grading lembut (Porter-Duff SrcOver premultiplied).
            float verticalBias = mix(0.85, 1.15, 1.0 - uv.y);
            float tintA = clamp(iGradeAlpha * verticalBias, 0.0, 0.24);
            rgb = iGradeColor * tintA + rgb * (1.0 - tintA);
            outA = clamp(tintA + outA * (1.0 - tintA), 0.0, 1.0);

            // 5. Radial Vignette.
            float vig = smoothstep(0.36, 0.94, dist) * iVignetteStrength;
            rgb = float3(0.03, 0.02, 0.06) * vig + rgb * (1.0 - vig);
            outA = clamp(vig + outA * (1.0 - vig), 0.0, 1.0);

            // 6. Fine animated film grain (mati otomatis bila iGrainStrength == 0).
            if (iGrainStrength > 0.001) {
                float n = hash12(floor(fragCoord * 0.5) + float2(fract(iTime * 7.13) * 191.0, fract(iTime * 3.71) * 137.0)) - 0.5;
                rgb = clamp(rgb + float3(n * iGrainStrength * outA), float3(0.0), float3(1.0));
            } else {
                rgb = clamp(rgb, float3(0.0), float3(1.0));
            }

            return half4(rgb, outA);
        }
    """
}
