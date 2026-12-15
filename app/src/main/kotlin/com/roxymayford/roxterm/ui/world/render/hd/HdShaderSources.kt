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
            float tintA = clamp(iGradeAlpha * verticalBias, 0.0, 0.42);
            float3 tintRgb = iGradeColor * tintA;
            float3 vigRgb = float3(0.02, 0.02, 0.05) * vig;

            float outA = clamp(tintA + vig * (1.0 - tintA), 0.0, 0.58);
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
     * Pass 3 (Ultra..Max): Volumetric Parallax Fog berlapis (2–3 lapis parallax latar + 1 lapis
     * kabut lantai foreground pada `EXTREME`/`MAX`) dengan fBm 2-oktaf deterministik, blending mulus
     * lintas zona Neraka/Bumi/Surga, dan *ember underglow* / *rim scattering* volumetrik.
     */
    const val ATMOSPHERIC_HAZE_AGSL: String = """
        uniform float2 iResolution;
        uniform float2 iCameraWorld;
        uniform float iWorldScale;
        uniform float iTime;
        uniform float iPulseScale;
        uniform float iHellSeamX;
        uniform float iHeavenSeamX;
        uniform float iGroundScreenY;
        uniform float iLavaCenterX;
        uniform float3 iEarthColor;
        uniform float3 iEarthRimColor;
        uniform float iEarthDensity;
        uniform float iLayerCount;
        uniform float iPassMode;

        float fogHash(float2 p) {
            float2 q = mod(p, 256.0);
            float h = dot(q, float2(127.1, 311.7));
            return fract(sin(h) * 43758.5453);
        }

        float fogNoise(float2 p) {
            float2 i = floor(p);
            float2 f = fract(p);
            float2 u = f * f * (3.0 - 2.0 * f);
            float a = fogHash(i);
            float b = fogHash(i + float2(1.0, 0.0));
            float c = fogHash(i + float2(0.0, 1.0));
            float d = fogHash(i + float2(1.0, 1.0));
            return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
        }

        float fogFbm2(float2 p) {
            float v = fogNoise(p) * 0.65;
            v += fogNoise(p * 2.07 + float2(13.7, 7.3)) * 0.35;
            return v;
        }

        half4 main(float2 fragCoord) {
            float2 safeRes = max(iResolution, float2(1.0, 1.0));
            float scale = max(iWorldScale, 0.25);
            float2 uv = fragCoord / safeRes;
            float t = iTime * max(iPulseScale, 0.0);

            // Bobot transisi mulus antar zona (feather 76 px) tanpa garis potong vertikal.
            float safeHeavenSeam = max(iHeavenSeamX, iHellSeamX);
            float hellToEarth = smoothstep(iHellSeamX - 76.0, iHellSeamX + 76.0, fragCoord.x);
            float earthToHeaven = smoothstep(safeHeavenSeam - 76.0, safeHeavenSeam + 76.0, fragCoord.x);
            float rawHell = 1.0 - hellToEarth;
            float rawHeaven = earthToHeaven;
            float rawEarth = max(hellToEarth * (1.0 - earthToHeaven), 0.0);
            float wSum = max(rawHell + rawEarth + rawHeaven, 0.0001);
            float hellW = rawHell / wSum;
            float earthW = rawEarth / wSum;
            float heavenW = rawHeaven / wSum;

            float3 hellCol = float3(0.32, 0.09, 0.13);
            float3 hellRim = float3(1.00, 0.40, 0.12);
            float3 heavenCol = float3(0.95, 0.92, 0.86);
            float3 heavenRim = float3(1.00, 0.94, 0.72);

            float3 baseFogCol = hellCol * hellW + iEarthColor * earthW + heavenCol * heavenW;
            float3 rimFogCol = hellRim * hellW + iEarthRimColor * earthW + heavenRim * heavenW;

            float aboveGroundWorld = (iGroundScreenY - fragCoord.y) / scale;

            // Mode 1: Foreground low-lying ground mist (1.12x parallax, hanya pita lantai).
            if (iPassMode >= 0.5) {
                if (aboveGroundWorld < -28.0 || aboveGroundWorld > 82.0) {
                    return half4(0.0);
                }
                float bandFg = smoothstep(-28.0, 8.0, aboveGroundWorld) * (1.0 - smoothstep(32.0, 82.0, aboveGroundWorld));
                if (bandFg <= 0.002) {
                    return half4(0.0);
                }

                float worldXFg = fragCoord.x / scale + iCameraWorld.x * 1.12 + t * 13.5;
                float worldYFg = (fragCoord.y - iGroundScreenY) / scale + iCameraWorld.y * 0.28;
                float nFg = fogFbm2(float2(worldXFg * 0.015, worldYFg * 0.032 - t * 0.22));
                float wispFg = smoothstep(0.28, 0.86, nFg);

                float fgDensity = (0.19 * hellW) + (clamp(iEarthDensity * 0.68, 0.05, 0.20) * earthW) + (0.16 * heavenW);

                float lavaDistFg = abs(fragCoord.x - iLavaCenterX) / max(scale * 115.0, 1.0);
                float lavaGlowFg = exp(-lavaDistFg * lavaDistFg) * hellW * smoothstep(52.0, -10.0, aboveGroundWorld);
                float underMixFg = clamp(lavaGlowFg * 0.85 + (1.0 - smoothstep(0.0, 44.0, aboveGroundWorld)) * hellW * 0.35, 0.0, 0.90);

                float3 colFg = mix(baseFogCol, rimFogCol, clamp(underMixFg + wispFg * 0.25, 0.0, 1.0));
                float alphaFg = clamp(bandFg * wispFg * fgDensity, 0.0, 0.22);
                return half4(colFg * alphaFg, alphaFg);
            }

            // Mode 0: Background parallax volumetric fog (Lapis 0 Far 0.18x, Lapis 1 Mid 0.42x, Lapis 2 Near-Mid 0.72x).
            float worldYNorm = (fragCoord.y / scale + iCameraWorld.y * 0.18) * 0.010;
            float x0 = (fragCoord.x / scale + iCameraWorld.x * 0.18 + t * 3.8) * 0.0065;
            float n0 = fogFbm2(float2(x0, worldYNorm));
            float band0 = smoothstep(0.14, 0.48, uv.y) * (1.0 - smoothstep(0.76, 1.0, uv.y));
            float layer0 = band0 * mix(0.55, 1.15, n0) * 0.42;

            float layer1 = 0.0;
            float n1 = n0;
            if (iLayerCount >= 1.5) {
                float x1 = (fragCoord.x / scale + iCameraWorld.x * 0.42 - t * 6.4) * 0.0105;
                float y1 = (fragCoord.y / scale + iCameraWorld.y * 0.35) * 0.016 + (n0 - 0.5) * 0.55;
                n1 = fogFbm2(float2(x1 + 19.3, y1));
                float band1 = smoothstep(0.24, 0.58, uv.y) * (1.0 - smoothstep(0.84, 1.0, uv.y));
                layer1 = band1 * smoothstep(0.22, 0.84, n1) * 0.54;
            }

            float layer2 = 0.0;
            float n2 = 0.5;
            if (iLayerCount >= 2.5) {
                float x2 = (fragCoord.x / scale + iCameraWorld.x * 0.72 + t * 10.2) * 0.0145;
                float y2 = (fragCoord.y - iGroundScreenY) / scale * 0.026 + (n1 - 0.5) * 0.45;
                n2 = fogFbm2(float2(x2 + 41.1, y2));
                float nearGroundBand = smoothstep(-24.0, 18.0, aboveGroundWorld) * (1.0 - smoothstep(72.0, 148.0, aboveGroundWorld));
                layer2 = nearGroundBand * smoothstep(0.24, 0.86, n2) * 0.58;
            }

            float fogDensitySum = layer0 + layer1 + layer2;
            float hellDens = iLayerCount >= 2.5 ? 0.30 : 0.24;
            float heavenDens = iLayerCount >= 2.5 ? 0.26 : 0.21;
            float zoneDensity = hellDens * hellW + iEarthDensity * earthW + heavenDens * heavenW;

            // Volumetric scattering: lava underglow di Neraka & rim scattering di awan/kabut.
            float lavaDist = abs(fragCoord.x - iLavaCenterX) / max(scale * 135.0, 1.0);
            float lavaScatter = exp(-lavaDist * lavaDist) * smoothstep(140.0, -18.0, aboveGroundWorld) * hellW;
            float rimScatter = clamp(
                lavaScatter * 0.90 +
                smoothstep(0.42, 0.86, n1 * 0.6 + n2 * 0.4) * (0.28 * heavenW + 0.22 * earthW + 0.16 * hellW),
                0.0,
                0.92
            );

            float3 fogColor = mix(baseFogCol, rimFogCol, rimScatter);
            float alpha = clamp(fogDensitySum * zoneDensity, 0.0, 0.38);
            return half4(fogColor * alpha, alpha);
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

            // Cahaya arah utama (Matahari/Bulan/Zona) dengan chiaroscuro self-shadowing sinematik:
            // sisi menghadap cahaya menerima key light tajam, sisi berlawanan jatuh ke bayangan dingin alami.
            float3 sunL = normalize(iSunDir);
            float rawSunDot = dot(n, sunL);
            float sunNdotL = clamp(rawSunDot, 0.0, 1.0);
            float backShadow = smoothstep(0.14, -0.54, rawSunDot);
            float3 coolShadowTint = mix(float3(1.0, 1.0, 1.0), float3(0.50, 0.54, 0.68), backShadow);
            float3 lighting = iAmbientColor * coolShadowTint + iSunColor * (0.10 + 0.90 * sunNdotL);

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
        uniform float4 iLakeRect;
        uniform float iLakeLiquid;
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
            if (iLakeLiquid > 0.5 &&
                fragCoord.x >= iLakeRect.x && fragCoord.x <= iLakeRect.z &&
                fragCoord.y >= iLakeRect.y && fragCoord.y <= iLakeRect.w) {
                float lkw = max(iLakeRect.z - iLakeRect.x, 1.0);
                float lkh = max(iLakeRect.w - iLakeRect.y, 1.0);
                float2 lkuv = float2((fragCoord.x - iLakeRect.x) / lkw, (fragCoord.y - iLakeRect.y) / lkh);
                float edgeMask = smoothstep(0.0, 0.08, lkuv.x) * (1.0 - smoothstep(0.92, 1.0, lkuv.x)) *
                    smoothstep(0.0, 0.16, lkuv.y) * (1.0 - smoothstep(0.92, 1.0, lkuv.y));
                float w1 = sin(fragCoord.y * 0.16 + t * 3.6 + fragCoord.x * 0.045);
                float w2 = cos(fragCoord.x * 0.11 - t * 2.7 + fragCoord.y * 0.09);
                uvOffset += float2(w1 * 1.9, w2 * 0.85) * edgeMask;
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

            // 3. Opsional HDR Bloom 1-pass ringan 4-tap diagonal (khusus mode EXTREME, 0 untuk MAX).
            if (iInlineBloomStrength > 0.005) {
                float4 bSum = float4(0.0);
                bSum += extractBright(iContent.eval(clamp(sampleCoord + float2(4.5, 4.5), float2(0.0), maxCoord))) * 0.25;
                bSum += extractBright(iContent.eval(clamp(sampleCoord + float2(-4.5, 4.5), float2(0.0), maxCoord))) * 0.25;
                bSum += extractBright(iContent.eval(clamp(sampleCoord + float2(4.5, -4.5), float2(0.0), maxCoord))) * 0.25;
                bSum += extractBright(iContent.eval(clamp(sampleCoord + float2(-4.5, -4.5), float2(0.0), maxCoord))) * 0.25;
                rgb += bSum.rgb * iInlineBloomStrength;
                outA = clamp(outA + bSum.a * iInlineBloomStrength * 0.55, 0.0, 1.0);
            }

            // 4. Time-of-day cinematic color grading lembut (Porter-Duff SrcOver premultiplied).
            float verticalBias = mix(0.85, 1.15, 1.0 - uv.y);
            float tintA = clamp(iGradeAlpha * verticalBias, 0.0, 0.40);
            rgb = iGradeColor * tintA + rgb * (1.0 - tintA);
            outA = clamp(tintA + outA * (1.0 - tintA), 0.0, 1.0);

            // 5. Radial Vignette.
            float vig = smoothstep(0.36, 0.94, dist) * iVignetteStrength;
            rgb = float3(0.02, 0.02, 0.05) * vig + rgb * (1.0 - vig);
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

    /**
     * Pass 10 (API 33+): Shader Air Danau Bumi HD 5-Tingkat (*Lake Water AGSL*) yang berskala
     * langsung dengan opsi grafik (`iQuality`: `0=OFF`, `1=BALANCED`, `2=ULTRA`, `3=EXTREME`, `4=MAX`):
     * - `0 (OFF)`: Air pixel-art retro bersih tanpa artefak titik/garis vertikal.
     * - `1 (BALANCED)`: Resolusi HD mulus tanpa blok piksel, meniskus gelombang anti-aliased,
     *   absorpsi optik Beer-Lambert, riak perspektif 2D, refleksi Fresnel langit/lentera, & kaustik dasar halus.
     * - `2 (ULTRA)`: + Jaring filamen kaustik domain-warped organik, kaustik dasar menari tajam,
     *   pendaran subsurface crest, serta refleksi siluet pemain, dermaga, & tepi berombak.
     * - `3 (EXTREME)`: + Berkas cahaya volumetrik diagonal bawah air & kilau spekular faset gelombang.
     * - `4 (MAX)`: + Dispersi prismatik halus pada puncak kaustik & cincin riak ganda interaktif.
     * Di atas puncak gelombang (`uv.y < surfaceY`) 100% transparan agar latar Bumi menyambung mulus.
     */
    const val LAKE_WATER_AGSL: String = """
        uniform float4 iRect;
        uniform float iTime;
        uniform float iPulseScale;
        uniform float iDawnFactor;
        uniform float iSunsetFactor;
        uniform float iNightFactor;
        uniform float iRippleNormX;
        uniform float iRippleAge;
        uniform float iPixelSize;
        uniform float iQuality;
        uniform float iPlayerNormX;
        uniform float iPlayerHeightNorm;
        uniform float iPlayerReflStrength;

        half4 main(float2 fragCoord) {
            if (fragCoord.x < iRect.x || fragCoord.x > iRect.z ||
                fragCoord.y < iRect.y || fragCoord.y > iRect.w) {
                return half4(0.0);
            }
            float w = max(iRect.z - iRect.x, 1.0);
            float h = max(iRect.w - iRect.y, 1.0);
            float isHd = step(0.5, iQuality);
            float pxStep = max(iPixelSize, 1.0);
            float2 localPx = fragCoord - iRect.xy;
            // OFF tetap retro piksel rapi; BALANCED..MAX memakai resolusi layar HD penuh mulus.
            float2 evalPx = isHd > 0.5 ? localPx : floor(localPx / pxStep) * pxStep;
            float2 uv = evalPx / float2(w, h);
            // Koordinat aspek proporsional dunia danau (9 ubin lebar x 2 ubin dalam).
            float2 wp = float2(uv.x * 9.0, uv.y * 2.0);

            float t = iTime * max(iPulseScale, 0.0);
            float wave1 = sin(wp.x * 2.7 + t * 2.2) * 0.016;
            float wave2 = sin(wp.x * 5.6 - t * 3.0 + 1.35) * 0.008;
            float wave3 = sin(wp.x * 11.4 + t * 4.2 + 2.7) * 0.0032 * isHd;

            float rippleWave = 0.0;
            float rippleRing = 0.0;
            if (iRippleAge >= 0.0 && iRippleAge < 1.8) {
                float distX = abs(uv.x - iRippleNormX) * 9.0;
                float radius1 = iRippleAge * 3.1;
                float fade = (1.0 - iRippleAge / 1.8) * exp(-distX * 0.52);
                rippleWave = sin((distX - radius1) * 13.5) * 0.017 * fade;
                float ring1 = 1.0 - smoothstep(0.0, 0.20, abs(distX - radius1));
                float ring2 = 0.0;
                if (iQuality >= 3.5) {
                    float radius2 = max(0.0, (iRippleAge - 0.16) * 2.55);
                    ring2 = (1.0 - smoothstep(0.0, 0.16, abs(distX - radius2))) * 0.65 * step(0.16, iRippleAge);
                }
                rippleRing = clamp(ring1 + ring2, 0.0, 1.0) * fade;
            }

            float surfaceY = 0.070 + wave1 + wave2 + wave3 + rippleWave;
            float aaBand = isHd > 0.5 ? (1.45 / h) : (0.35 / h);
            float belowMask = smoothstep(surfaceY - aaBand, surfaceY + aaBand, uv.y);
            if (belowMask <= 0.002) {
                return half4(0.0);
            }

            float depth = clamp((uv.y - surfaceY) / max(1.0 - surfaceY, 0.01), 0.0, 1.0);

            // 1. Absorpsi optik Beer-Lambert 3-lapis (aquamarine permukaan -> cerulean -> sapphire dalam).
            float3 surfDay = float3(0.24, 0.78, 0.96);
            float3 midDay = float3(0.09, 0.44, 0.76);
            float3 deepDay = float3(0.04, 0.16, 0.39);
            float3 surfNight = float3(0.04, 0.12, 0.28);
            float3 midNight = float3(0.02, 0.07, 0.20);
            float3 deepNight = float3(0.01, 0.03, 0.10);

            float3 surfCol = mix(surfDay, surfNight, iNightFactor * 0.84);
            float3 midCol = mix(midDay, midNight, iNightFactor * 0.86);
            float3 deepCol = mix(deepDay, deepNight, iNightFactor * 0.88);

            // Pantulan warna atmosfer fajar (rose-gold) & senja (amber keemasan).
            surfCol = mix(surfCol, float3(0.95, 0.62, 0.68), iDawnFactor * 0.42);
            surfCol = mix(surfCol, float3(0.98, 0.56, 0.30), iSunsetFactor * 0.48);
            midCol = mix(midCol, float3(0.42, 0.34, 0.58), iDawnFactor * 0.26);
            midCol = mix(midCol, float3(0.56, 0.32, 0.36), iSunsetFactor * 0.30);

            float3 col = depth < 0.38
                ? mix(surfCol, midCol, smoothstep(0.0, 0.38, depth))
                : mix(midCol, deepCol, pow(clamp((depth - 0.38) / 0.62, 0.0001, 1.0), 0.88));

            // 2. Riak permukaan perspektif 2D sejati (bergantung pada X DAN kedalaman terforeshorten — nol garis vertikal!).
            float perspY = log(max(depth + 0.085, 0.01)) * 3.4;
            float wSlopeA = sin(wp.x * 6.8 + perspY * 3.6 + t * 2.5);
            float wSlopeB = cos(wp.x * 10.6 - perspY * 4.4 - t * 2.1 + sin(wp.x * 2.4 + t * 0.9));
            float rippleField = (wSlopeA * 0.55 + wSlopeB * 0.45);
            float surfaceBand = exp(-depth * 4.2);

            if (isHd > 0.5) {
                // Refleksi Fresnel langit + nuansa hijau tepi padang Bumi di bagian permukaan atas.
                float fresnel = pow(clamp(1.0 - depth, 0.0001, 1.0), 2.7);
                float3 skyReflect = mix(float3(0.66, 0.90, 1.0), float3(0.08, 0.16, 0.34), iNightFactor * 0.88);
                skyReflect = mix(skyReflect, float3(1.0, 0.74, 0.52), max(iDawnFactor * 0.7, iSunsetFactor));
                float waveReflectMask = smoothstep(-0.25, 0.72, rippleField) * fresnel;
                col = mix(col, skyReflect, waveReflectMask * 0.36);

                // Pita riak tipis berkilau mendatar mengikuti perspektif air.
                float horizWavelet = smoothstep(0.64, 0.95, rippleField) * surfaceBand;
                col += skyReflect * horizWavelet * 0.26;

                // Pantulan hangat lentera dermaga kayu di sisi kanan danau (hanya menyala sore & malam).
                float lanternDx = (uv.x - 0.91) * 7.5;
                float lanternSpread = exp(-lanternDx * lanternDx * (1.2 + depth * 1.4)) * exp(-depth * 2.2);
                float lanternShimmer = 0.58 + 0.42 * sin(perspY * 6.5 - t * 4.8 + wp.x * 8.0);
                float lanternWeight = max(iNightFactor, iSunsetFactor) *
                    (iQuality >= 3.5 ? 0.52 : 0.34);
                col += float3(1.0, 0.78, 0.34) * lanternSpread * lanternShimmer * lanternWeight;

                // 2b. ULTRA+ (iQuality >= 1.5): Refleksi terdistorsi gelombang (tepi rumput, dermaga, & siluet Devil).
                if (iQuality >= 1.5) {
                    float reflShiftX = rippleField * (0.012 + depth * 0.016);
                    float reflU = uv.x + reflShiftX;
                    float waveBreak = 0.62 + 0.38 * smoothstep(-0.35, 0.65, rippleField);

                    // Pantulan tepi rumput kiri & dermaga kayu kanan yang memudar mengikuti Fresnel.
                    float leftShoreRefl = (1.0 - smoothstep(0.02, 0.11, reflU)) * exp(-depth * 4.0) * fresnel;
                    float3 grassReflCol = mix(float3(0.22, 0.56, 0.34), float3(0.10, 0.24, 0.26), iNightFactor * 0.75);
                    col = mix(col, grassReflCol, clamp(leftShoreRefl * waveBreak * 0.44, 0.0, 0.50));

                    float dockDeckRefl = smoothstep(0.84, 0.94, reflU) * exp(-depth * 3.4) * fresnel;
                    float dockPostMask = 1.0 - smoothstep(0.0, 0.016, abs(reflU - 0.90)) +
                        (1.0 - smoothstep(0.0, 0.014, abs(reflU - 0.965)));
                    float dockRefl = clamp(dockDeckRefl + clamp(dockPostMask, 0.0, 1.0) * exp(-depth * 2.5) * 0.65, 0.0, 1.0);
                    float3 dockWoodCol = mix(float3(0.44, 0.28, 0.18), float3(0.20, 0.14, 0.16), iNightFactor * 0.70);
                    col = mix(col, dockWoodCol, clamp(dockRefl * waveBreak * 0.46, 0.0, 0.52));

                    // Pantulan siluet pemain Devil terbalik & berombak di permukaan danau.
                    if (iPlayerReflStrength > 0.01) {
                        float reflHeadY = clamp(0.68 + iPlayerHeightNorm * 0.18, 0.18, 0.92);
                        float reflSpanY = max(reflHeadY - iPlayerHeightNorm * 0.30, 0.16);
                        float pNormY = clamp((depth - iPlayerHeightNorm * 0.30) / max(reflSpanY, 0.05), 0.0, 1.0);
                        float pDx = (reflU - iPlayerNormX) * 9.0;
                        // Profil siluet chibi: bagian tubuh/jubah melebar sedikit di bawah permukaan lalu meruncing ke kepala.
                        float halfW = mix(0.32, 0.18, smoothstep(0.18, 0.88, pNormY));
                        float horizEnv = 1.0 - smoothstep(halfW * 0.55, halfW, abs(pDx));
                        float vertEnv = smoothstep(0.0, 0.08, depth - iPlayerHeightNorm * 0.22) *
                            (1.0 - smoothstep(reflHeadY * 0.72, reflHeadY, depth));
                        float silhouetteMask = horizEnv * vertEnv * exp(-depth * 2.1) * fresnel * waveBreak * iPlayerReflStrength;
                        float3 devilReflCol = mix(float3(0.36, 0.14, 0.24), float3(0.16, 0.09, 0.20), iNightFactor * 0.65);
                        col = mix(col, devilReflCol, clamp(silhouetteMask * 0.62, 0.0, 0.58));
                    }
                }
            } else {
                // Mode OFF (Retro): garis riak horizontal piksel sederhana & bersih.
                float retroRipple = smoothstep(0.76, 0.94, rippleField) * surfaceBand;
                col += float3(0.65, 0.90, 1.0) * retroRipple * 0.22;
            }

            // 3. ULTRA+ (iQuality >= 2.0): Jaring filamen kaustik domain-warped organik + subsurface glow.
            if (iQuality >= 1.5) {
                float2 cw1 = float2(wp.x * 2.15 + t * 0.62, wp.y * 2.65 - t * 0.42);
                float warp1 = sin(cw1.x * 1.6 + cw1.y * 1.25 + t * 0.75) * 0.58 +
                    cos(cw1.x * 0.85 - cw1.y * 2.05 - t * 0.55) * 0.42;
                float ridge1 = 1.0 - abs(sin(cw1.x * 2.05 + warp1 * 1.42 + sin(cw1.y * 2.35 - t * 0.85)));

                float2 cw2 = float2(wp.x * 2.95 - t * 0.48 + 1.8, wp.y * 3.25 + t * 0.35);
                float warp2 = cos(cw2.x * 1.35 - cw2.y * 1.55 + t * 0.68) * 0.52;
                float ridge2 = 1.0 - abs(sin(cw2.y * 2.15 - cw2.x * 1.28 + warp2 * 1.48 + t * 0.52));

                float webLine = pow(clamp(ridge1 * 0.56 + ridge2 * 0.44, 0.0001, 1.0), 4.6) * 0.58;
                float webNode = pow(clamp(ridge1 * ridge2, 0.0001, 1.0), 3.1) * 0.86;
                float caustic = clamp(webLine + webNode, 0.0, 1.0);
                float causticMask = smoothstep(0.03, 0.16, depth) * (1.0 - smoothstep(0.58, 0.98, depth));

                float3 causticTint = mix(float3(0.56, 0.96, 1.0), float3(1.0, 0.82, 0.54), max(iDawnFactor * 0.6, iSunsetFactor * 0.85));
                causticTint = mix(causticTint, float3(0.45, 0.72, 1.0), iNightFactor * 0.65);
                float causticStrength = (iQuality >= 3.5 ? 0.52 : (iQuality >= 2.5 ? 0.44 : 0.36)) * (1.0 - iNightFactor * 0.32);

                if (iQuality >= 3.5) {
                    // Dispersi prismatik mikro pada ujung filamen kaustik untuk kejernihan kristal MAX.
                    float ridgeShift = 1.0 - abs(sin((cw1.x + 0.055) * 2.05 + warp1 * 1.42 + sin(cw1.y * 2.35 - t * 0.85)));
                    float cShift = pow(clamp(ridgeShift * ridge2, 0.0001, 1.0), 3.3);
                    float3 prismCaustic = float3(
                        caustic * 0.92 + cShift * 0.18,
                        caustic,
                        caustic * 0.96 + webNode * 0.16
                    );
                    col += prismCaustic * causticTint * causticMask * causticStrength;
                } else {
                    col += causticTint * caustic * causticMask * causticStrength;
                }

                // Subsurface scattering (SSS) hijau-toska lembut tepat di bawah puncak ombak tipis.
                float sss = exp(-depth * 6.8) * smoothstep(0.0, 0.08, depth) * (0.65 + 0.35 * sin(wp.x * 2.7 + t * 2.2));
                float3 sssColor = mix(float3(0.18, 0.86, 0.82), float3(0.96, 0.58, 0.36), iSunsetFactor * 0.55);
                col += sssColor * sss * (0.24 - iNightFactor * 0.14);
            }

            // 4. EXTREME+ (iQuality >= 3.0): Berkas cahaya volumetrik diagonal bawah air & kilau mikro spekular.
            if (iQuality >= 2.5) {
                float rayCoord = wp.x * 1.42 + wp.y * 0.92;
                float rayA = sin(rayCoord * 2.4 + t * 0.55) * 0.5 + 0.5;
                float rayB = cos(rayCoord * 4.1 - t * 0.42 + 1.2) * 0.5 + 0.5;
                float rayBeam = pow(clamp(rayA * rayB, 0.0001, 1.0), 2.8);
                float rayAtten = smoothstep(0.02, 0.14, depth) * exp(-depth * 1.75) *
                    smoothstep(0.04, 0.14, uv.x) * (1.0 - smoothstep(0.86, 0.96, uv.x));
                float3 rayTint = mix(float3(0.76, 0.96, 1.0), float3(1.0, 0.82, 0.52), max(iDawnFactor * 0.65, iSunsetFactor * 0.85));
                rayTint = mix(rayTint, float3(0.46, 0.68, 0.98), iNightFactor * 0.72);
                col += rayTint * rayBeam * rayAtten * (0.26 - iNightFactor * 0.10);

                // Kilau mikro spekular faset gelombang di permukaan (2D terhadap X & perspY).
                float facetNoise = sin(wp.x * 17.5 + perspY * 5.2 + t * 3.4) * cos(wp.x * 13.0 - perspY * 6.8 - t * 2.7);
                float sparkle = smoothstep(0.84, 0.985, facetNoise) * exp(-depth * 5.8);
                float3 glintCol = mix(float3(0.95, 0.99, 1.0), float3(1.0, 0.90, 0.68), iSunsetFactor * 0.75);
                col += glintCol * sparkle * (iQuality >= 3.5 ? 0.68 : 0.48);
            }

            // 5. Meniskus puncak gelombang kristal, busa tepi tebing lembut, dan riak pancing interaktif.
            float crestWidth = isHd > 0.5 ? 0.040 : 0.052;
            float crestRim = 1.0 - smoothstep(0.0, crestWidth, depth);
            float crestSubRim = (1.0 - smoothstep(0.0, crestWidth * 2.1, depth)) * 0.35;
            float shoreFoam = ((1.0 - smoothstep(0.0, 0.042, uv.x)) + (1.0 - smoothstep(0.958, 1.0, uv.x))) *
                exp(-depth * 5.5) * (0.55 + 0.45 * sin(t * 2.8 + wp.y * 5.0));
            float rippleFoam = rippleRing * exp(-depth * 4.5);
            float foamMask = clamp(crestRim * 0.74 + crestSubRim + shoreFoam * 0.48 + rippleFoam * 0.88, 0.0, 1.0);
            float3 foamCol = mix(float3(0.90, 0.98, 1.0), float3(1.0, 0.92, 0.80), max(iDawnFactor * 0.5, iSunsetFactor * 0.7));
            foamCol = mix(foamCol, float3(0.62, 0.78, 0.96), iNightFactor * 0.62);
            col = mix(col, foamCol, foamMask * 0.82);

            // 6. Penggelapan kontak tebing tepi & dasar danau (ambient occlusion 2.5D halus).
            float bankAo = smoothstep(0.0, 0.05, uv.x) * (1.0 - smoothstep(0.95, 1.0, uv.x));
            col *= mix(0.74, 1.0, bankAo);
            col *= mix(1.0, 0.66, smoothstep(0.74, 1.0, depth));

            // 7. BALANCED+ (isHd > 0.5): Kaustik proyeksi dasar danau terforeshorten (*Animated Lakebed Floor Caustics*).
            if (isHd > 0.5) {
                float floorMask = smoothstep(0.52, 0.80, depth) * (1.0 - smoothstep(0.94, 1.0, depth)) * bankAo;
                float2 fp = float2(wp.x * 2.55 + sin(wp.y * 2.4 + t * 0.85) * 0.32, (depth - 0.50) * 7.2);
                float fWave1 = 1.0 - abs(sin(fp.x * 2.25 + fp.y * 1.45 - t * 1.05));
                float fWave2 = 1.0 - abs(cos(fp.x * 1.75 - fp.y * 2.15 + t * 0.82 + 0.9));
                float floorCell = pow(clamp(fWave1 * fWave2, 0.0001, 1.0), 3.0) * 0.85 +
                    pow(clamp(fWave1 * 0.52 + fWave2 * 0.48, 0.0001, 1.0), 5.2) * 0.45;
                float floorStrength = (iQuality >= 3.5 ? 0.52 : (iQuality >= 2.5 ? 0.44 : (iQuality >= 1.5 ? 0.36 : 0.22))) *
                    (1.0 - iNightFactor * 0.38);
                float3 floorTint = mix(float3(0.48, 0.94, 0.98), float3(1.0, 0.80, 0.50), max(iDawnFactor * 0.55, iSunsetFactor * 0.80));
                floorTint = mix(floorTint, float3(0.38, 0.62, 0.96), iNightFactor * 0.65);

                if (iQuality >= 3.5) {
                    float fShift1 = 1.0 - abs(sin((fp.x + 0.06) * 2.25 + fp.y * 1.45 - t * 1.05));
                    float floorShift = pow(clamp(fShift1 * fWave2, 0.0001, 1.0), 3.0);
                    float3 prismFloor = float3(
                        floorCell * 0.92 + floorShift * 0.20,
                        floorCell,
                        floorCell * 0.95 + floorShift * 0.12
                    );
                    col += prismFloor * floorTint * floorMask * floorStrength;
                } else {
                    col += floorTint * floorCell * floorMask * floorStrength;
                }
            }

            col = clamp(col, float3(0.0), float3(1.0));

            float baseAlpha = mix(0.70, 0.93, pow(clamp(depth, 0.0001, 1.0), 0.72));
            float alpha = clamp((baseAlpha + foamMask * 0.16) * belowMask, 0.0, 0.96);
            return half4(col * alpha, alpha);
        }
    """

    /**
     * Pass 11 (API 33+): Shader Danau Es Beku Musim Salju HD 5-Tingkat (*Frozen Lake Ice AGSL*)
     * berskala dengan opsi grafik (`iQuality`: `0=OFF..4=MAX`), menampilkan kilau kaca glasial,
     * retakan kristal bercabang organik, gelembung beku berlapis, dan kilau prismatik di mode `MAX`.
     */
    const val FROZEN_LAKE_ICE_AGSL: String = """
        uniform float4 iRect;
        uniform float iTime;
        uniform float iPulseScale;
        uniform float iNightFactor;
        uniform float iStormIntensity;
        uniform float iPixelSize;
        uniform float iQuality;

        half4 main(float2 fragCoord) {
            if (fragCoord.x < iRect.x || fragCoord.x > iRect.z ||
                fragCoord.y < iRect.y || fragCoord.y > iRect.w) {
                return half4(0.0);
            }
            float w = max(iRect.z - iRect.x, 1.0);
            float h = max(iRect.w - iRect.y, 1.0);
            float isHd = step(0.5, iQuality);
            float pxStep = max(iPixelSize, 1.0);
            float2 localPx = fragCoord - iRect.xy;
            float2 evalPx = isHd > 0.5 ? localPx : floor(localPx / pxStep) * pxStep;
            float2 uv = evalPx / float2(w, h);
            float2 wp = float2(uv.x * 9.0, uv.y * 2.0);
            float t = iTime * max(iPulseScale, 0.0);

            // Gradien es kristal glasial dari kerak salju atas hingga es biru-nila dalam.
            float3 topIce = mix(float3(0.86, 0.97, 1.0), float3(0.52, 0.72, 0.92), iNightFactor * 0.65);
            float3 midIce = mix(float3(0.40, 0.78, 0.95), float3(0.20, 0.44, 0.70), iNightFactor * 0.70);
            float3 deepIce = mix(float3(0.13, 0.34, 0.58), float3(0.06, 0.16, 0.36), iNightFactor * 0.74);
            float3 col = uv.y < 0.24
                ? mix(topIce, midIce, smoothstep(0.0, 0.24, uv.y))
                : mix(midIce, deepIce, smoothstep(0.24, 1.0, uv.y));

            // Pita kilau kaca es diagonal.
            float diag = sin((wp.x * 1.85 + wp.y * 1.45) * 3.14159);
            float sheenBand = smoothstep(0.68, 0.96, diag) * (1.0 - uv.y * 0.62);
            col += float3(0.24, 0.35, 0.44) * sheenBand;

            // Retakan kristal es organik (filamen tipis melengkung, lebih kaya pada ULTRA..MAX).
            float crackWarp = sin(wp.y * 4.2 + sin(wp.x * 2.1) * 1.4) * 0.85;
            float crackField = abs(sin(wp.x * 3.8 + crackWarp));
            float crackLine = (1.0 - smoothstep(0.0, isHd > 0.5 ? 0.040 : 0.065, crackField)) *
                smoothstep(0.05, 0.16, uv.y) * (1.0 - smoothstep(0.56, 0.88, uv.y));
            col = mix(col, float3(0.94, 0.99, 1.0), crackLine * (isHd > 0.5 ? 0.52 : 0.40));

            if (iQuality >= 1.5) {
                // Retakan dalam lapisan kedua (efek paralaks kedalaman es).
                float deepCrack = 1.0 - smoothstep(0.0, 0.036, abs(sin(wp.x * 5.2 - wp.y * 3.4 + cos(wp.x * 1.7) * 1.2)));
                float deepMask = smoothstep(0.24, 0.46, uv.y) * (1.0 - smoothstep(0.72, 0.96, uv.y));
                col += float3(0.26, 0.52, 0.72) * deepCrack * deepMask * 0.42;

                // Gelembung udara kecil terperangkap pada 2 kedalaman es.
                float b1 = smoothstep(0.93, 0.992, sin(wp.x * 11.0 + 0.5) * cos(wp.y * 13.0));
                float b2 = smoothstep(0.94, 0.995, sin(wp.x * 17.0 - 1.2) * cos(wp.y * 19.0 + 0.8));
                float bMask = smoothstep(0.18, 0.42, uv.y) * (1.0 - smoothstep(0.76, 0.96, uv.y));
                col += float3(0.32, 0.46, 0.56) * (b1 * 0.65 + b2 * 0.45) * bMask;
            }

            // Kerak tepi salju atas & kilau kristal es (dengan nuansa prismatik di EXTREME/MAX).
            float crust = 1.0 - smoothstep(0.0, 0.085, uv.y);
            float bankFrost = (1.0 - smoothstep(0.0, 0.065, uv.x)) + (1.0 - smoothstep(0.935, 1.0, uv.x));
            col = mix(col, float3(0.95, 0.98, 1.0), clamp(crust * (0.72 + iStormIntensity * 0.22) + bankFrost * 0.30, 0.0, 0.92));

            if (iQuality >= 2.5) {
                float sp = smoothstep(0.92, 0.992, sin(wp.x * 15.5 + t * 1.3) * cos(wp.y * 14.0 - t * 0.9)) * (1.0 - uv.y * 0.85);
                float3 spCol = iQuality >= 3.5
                    ? float3(0.68 + 0.32 * sin(wp.x * 6.0 + t), 0.90, 1.0)
                    : float3(0.86, 0.95, 1.0);
                col += spCol * sp * (iQuality >= 3.5 ? 0.58 : 0.42);
            }

            // Garis tepi es atas 1 piksel agar terbaca tegas sebagai permukaan padat yang dapat diinjak.
            if (uv.y < (pxStep / h) * 1.05) {
                col = float3(0.14, 0.24, 0.38);
            }

            col = clamp(col, float3(0.0), float3(1.0));
            return half4(col * 0.96, 0.96);
        }
    """

    /**
     * Pass 12 (Balanced..Max, API 33+): Shader Efek Status Bot (*Bot Status FX AGSL*):
     * - **CRT Glitch + Scanline + RGB Split** untuk Sloth (`ENGINEER`), Greed (`CYBORG`), Commander, & bot saat `ERROR`.
     * - **1px Pixel-Art Outline Pulse** saat bot dipilih (`iHighlightPulse > 0.01`).
     * - **Pixel Dissolve** saat bot baru muncul / terhubung kembali (`iDissolveProgress < 0.995`).
     */
    const val BOT_STATUS_FX_AGSL: String = """
        uniform shader iSprite;
        uniform float4 iDstRect;
        uniform float iPixelSize;
        uniform float iTime;
        uniform float iPulseScale;
        uniform float iErrorGlitch;
        uniform float iDissolveProgress;
        uniform float iHighlightPulse;
        uniform float3 iOutlineColor;
        uniform float iIsCrtBot;

        float botHash(float2 p) {
            float2 q = mod(p, 256.0);
            return fract(sin(dot(q, float2(127.1, 311.7))) * 43758.5453);
        }

        half4 sampleBounded(float2 coord) {
            if (coord.x < iDstRect.x || coord.x >= iDstRect.z ||
                coord.y < iDstRect.y || coord.y >= iDstRect.w) {
                return half4(0.0);
            }
            return iSprite.eval(coord);
        }

        half4 main(float2 fragCoord) {
            float w = max(iDstRect.z - iDstRect.x, 1.0);
            float h = max(iDstRect.w - iDstRect.y, 1.0);
            float px = max(iPixelSize, 1.0);
            float2 localPx = fragCoord - iDstRect.xy;
            float2 uv = localPx / float2(w, h);
            float t = iTime * max(iPulseScale, 0.0);

            float2 sampleCoord = fragCoord;
            float bandTear = 0.0;

            // 1. CRT horizontal tear glitch saat bot berstatus ERROR (lebih intens pada Sloth/Greed/Commander).
            if (iErrorGlitch > 0.05) {
                float bandIdx = floor(localPx.y / (px * 3.0));
                float qTime = iPulseScale > 0.5 ? floor(t * 9.0) : 1.0;
                float rnd = botHash(float2(bandIdx, qTime));
                float activeBurst = step(0.68, botHash(float2(qTime * 0.37, 7.0)));
                if (rnd > 0.78 && activeBurst > 0.5) {
                    bandTear = (rnd - 0.88) * (10.0 + iIsCrtBot * 8.0) * px * iErrorGlitch;
                    sampleCoord.x += bandTear;
                }
            }

            half4 base = sampleBounded(sampleCoord);
            float a = float(base.a);
            float3 straightRgb = a > 0.01 ? float3(base.rgb) / a : float3(0.0);

            // 2. 1-pixel cardinal outline pulse saat bot dipilih (`iHighlightPulse > 0`).
            if (a <= 0.12 && iHighlightPulse > 0.01) {
                float aL = float(sampleBounded(sampleCoord + float2(-px, 0.0)).a);
                float aR = float(sampleBounded(sampleCoord + float2(px, 0.0)).a);
                float aU = float(sampleBounded(sampleCoord + float2(0.0, -px)).a);
                float aD = float(sampleBounded(sampleCoord + float2(0.0, px)).a);
                float neighborMax = max(max(aL, aR), max(aU, aD));
                if (neighborMax > 0.40) {
                    float rimA = clamp(0.42 + 0.52 * iHighlightPulse, 0.0, 0.94);
                    return half4(iOutlineColor * rimA, rimA);
                }
            }

            if (a <= 0.01) {
                return half4(0.0);
            }

            // 3. Pixel Dissolve bawah-ke-atas saat bot spawn dengan tepi pendaran cyan-gold.
            if (iDissolveProgress < 0.995) {
                float blockSz = max(px * 2.0, 2.0);
                float2 cell = floor(localPx / blockSz);
                float cellNoise = botHash(cell);
                float threshold = clamp((1.0 - uv.y) * 0.65 + cellNoise * 0.35, 0.0, 1.0);
                if (iDissolveProgress < threshold) {
                    return half4(0.0);
                }
                float edgeBand = smoothstep(threshold - 0.08, threshold, iDissolveProgress) *
                    (1.0 - smoothstep(threshold, threshold + 0.14, iDissolveProgress));
                float3 sparkCol = mix(float3(0.26, 0.92, 1.0), float3(1.0, 0.85, 0.30), cellNoise);
                straightRgb = mix(straightRgb, sparkCol, clamp(edgeBand * 1.15, 0.0, 0.95));
            }

            // 4. CRT RGB split + scanlines + crimson alert saat status ERROR.
            if (iErrorGlitch > 0.05) {
                float splitPx = px * (0.65 + 0.95 * iIsCrtBot) * iErrorGlitch;
                half4 sR = sampleBounded(sampleCoord + float2(splitPx, 0.0));
                half4 sB = sampleBounded(sampleCoord - float2(splitPx, 0.0));
                if (float(sR.a) > 0.15) {
                    straightRgb.r = mix(straightRgb.r, float(sR.r) / float(sR.a), 0.70);
                }
                if (float(sB.a) > 0.15) {
                    straightRgb.b = mix(straightRgb.b, float(sB.b) / float(sB.a), 0.70);
                }

                float scanWave = 0.5 + 0.5 * sin(localPx.y * (3.14159 / max(px * 0.55, 1.0)) + t * 14.0);
                float scanDark = mix(1.0, 0.74 + 0.26 * scanWave, clamp(0.45 + 0.45 * iIsCrtBot, 0.0, 1.0) * iErrorGlitch);
                straightRgb *= scanDark;
                float crimsonMix = (0.16 + 0.14 * iIsCrtBot + (abs(bandTear) > 0.1 ? 0.18 : 0.0)) * iErrorGlitch;
                straightRgb = mix(straightRgb, float3(1.0, 0.20, 0.26), clamp(crimsonMix, 0.0, 0.45));
            }

            straightRgb = clamp(straightRgb, float3(0.0), float3(1.0));
            return half4(straightRgb * a, a);
        }
    """

    /**
     * Pass 13 (Ultra..Max, API 33+): Tetesan Hujan di Tepi Lensa Kamera (*Lens Raindrops AGSL*).
     * Hanya aktif di bingkai luar viewport agar area gameplay tengah tetap 100% jernih.
     */
    const val LENS_RAINDROPS_AGSL: String = """
        uniform float2 iResolution;
        uniform float iTime;
        uniform float iPulseScale;
        uniform float iRainIntensity;
        uniform float iNightFactor;

        float dropHash(float2 p) {
            float2 q = mod(p, 256.0);
            return fract(sin(dot(q, float2(127.1, 311.7))) * 43758.5453);
        }

        float evalDropLayer(float2 fragCoord, float gridScale, float speed, float t, float densityGate) {
            float2 uvGrid = fragCoord / gridScale;
            float2 cell = floor(uvGrid);
            float rnd = dropHash(cell);
            if (rnd < densityGate) {
                return 0.0;
            }
            float slide = fract(t * speed * (0.55 + rnd * 0.65) + rnd * 3.17);
            float2 local = fract(uvGrid);
            float jitterX = 0.28 + 0.44 * dropHash(cell + float2(5.1, 2.3));
            float dropY = 0.16 + slide * 0.70;
            float2 d = float2((local.x - jitterX) * 1.15, (local.y - dropY) * 0.86);
            float r = length(d);
            float radius = 0.12 + 0.09 * fract(rnd * 17.3);
            float body = 1.0 - smoothstep(radius * 0.72, radius, r);
            float trailX = 1.0 - smoothstep(0.0, radius * 0.36, abs(local.x - jitterX));
            float trailY = smoothstep(dropY - 0.32, dropY, local.y) * step(local.y, dropY);
            float spec = 1.0 - smoothstep(0.0, radius * 0.42, length(d - float2(-radius * 0.28, -radius * 0.28)));
            return clamp(body * 0.72 + trailX * trailY * 0.26 + spec * 0.55, 0.0, 1.0);
        }

        half4 main(float2 fragCoord) {
            if (iRainIntensity <= 0.08) {
                return half4(0.0);
            }
            float2 safeRes = max(iResolution, float2(1.0, 1.0));
            float2 uv = fragCoord / safeRes;
            float t = iTime * max(iPulseScale, 0.0);

            // Bingkai tepi layar (pusat gameplay dibiarkan jernih).
            float edgeX = max(1.0 - smoothstep(0.04, 0.22, uv.x), smoothstep(0.78, 0.96, uv.x));
            float edgeY = max(1.0 - smoothstep(0.04, 0.20, uv.y), smoothstep(0.80, 0.96, uv.y));
            float frameMask = max(edgeX, edgeY * 0.85);
            if (frameMask <= 0.01) {
                return half4(0.0);
            }

            float gate = mix(0.86, 0.56, clamp(iRainIntensity, 0.0, 1.0));
            float d1 = evalDropLayer(fragCoord, 84.0, 0.11, t, gate);
            float d2 = evalDropLayer(fragCoord + float2(37.0, 19.0), 58.0, 0.16, t, gate + 0.08);
            float dropVal = clamp(d1 + d2 * 0.75, 0.0, 1.0);

            float3 dropCol = mix(float3(0.82, 0.94, 1.0), float3(0.58, 0.76, 0.98), clamp(iNightFactor, 0.0, 1.0));
            float alpha = clamp(dropVal * frameMask * iRainIntensity * 0.34, 0.0, 0.34);
            return half4(dropCol * alpha, alpha);
        }
    """

    /**
     * Pass 14 (Balanced..Max, API 33+): Vertex-Like Wind Sway untuk Rumput, Bunga, Semak, & Kain Bilik.
     */
    const val WIND_SWAY_AGSL: String = """
        uniform shader iTiles;
        uniform float4 iDstRect;
        uniform float iTime;
        uniform float iWindStrength;
        uniform float iAnchorTop;
        uniform float iSeed;
        uniform float iPixelSize;

        half4 main(float2 fragCoord) {
            float w = max(iDstRect.z - iDstRect.x, 1.0);
            float h = max(iDstRect.w - iDstRect.y, 1.0);
            if (fragCoord.y < iDstRect.y || fragCoord.y >= iDstRect.w) {
                return half4(0.0);
            }
            float2 localUv = float2((fragCoord.x - iDstRect.x) / w, (fragCoord.y - iDstRect.y) / h);
            float bendRaw = iAnchorTop > 0.5 ? localUv.y : (1.0 - localUv.y);
            float bendFactor = pow(clamp(bendRaw, 0.0001, 1.0), 1.55);

            float wave = sin(iTime * 2.8 + iSeed * 1.7 + localUv.y * 1.9) +
                0.35 * sin(iTime * 5.2 + iSeed * 3.1);
            float px = max(iPixelSize, 1.0);
            float rawShiftPx = wave * iWindStrength * bendFactor * px;
            // Kuantisasi ringan mengikuti grid piksel agar tepi pixel art tetap tegas.
            float steppedShiftPx = floor(rawShiftPx + 0.5);

            float sampleX = fragCoord.x - steppedShiftPx;
            if (sampleX < iDstRect.x || sampleX >= iDstRect.z) {
                return half4(0.0);
            }
            return iTiles.eval(float2(sampleX, fragCoord.y));
        }
    """

    /**
     * Pass 15 (API 33+): Transisi Layar Dunia <-> Terminal (*Pixelate + Portal Dissolve AGSL*).
     */
    const val SCREEN_TRANSITION_PIXELATE_AGSL: String = """
        uniform shader iContent;
        uniform float2 iResolution;
        uniform float iProgress;
        uniform float iDirection;
        uniform float iMaxBlockPx;

        float transHash(float2 p) {
            float2 q = mod(p, 256.0);
            return fract(sin(dot(q, float2(127.1, 311.7))) * 43758.5453);
        }

        half4 main(float2 fragCoord) {
            float2 safeRes = max(iResolution, float2(1.0, 1.0));
            if (fragCoord.x < 0.0 || fragCoord.y < 0.0 ||
                fragCoord.x >= safeRes.x || fragCoord.y >= safeRes.y) {
                return half4(0.0);
            }

            float p = clamp(iProgress, 0.0, 1.0);
            float intensity = sin(p * 3.14159265);
            if (intensity <= 0.005) {
                return iContent.eval(fragCoord);
            }

            float blockPx = max(1.0, mix(1.0, max(iMaxBlockPx, 1.0), intensity * intensity));
            float2 cell = floor(fragCoord / blockPx);
            float2 centerCoord = clamp((cell + float2(0.5, 0.5)) * blockPx, float2(0.0, 0.0), max(safeRes - float2(1.0, 1.0), float2(1.0, 1.0)));
            half4 sampled = iContent.eval(centerCoord);

            float rnd = transHash(cell);
            float dissolveMask = smoothstep(0.45, 0.96, intensity + (rnd - 0.5) * 0.42);
            float3 voidCol = float3(0.05, 0.03, 0.09);
            float3 sparkCol = iDirection >= 0.0
                ? float3(0.25, 0.88, 1.00)
                : float3(1.00, 0.82, 0.24);
            float sparkEdge = smoothstep(0.30, 0.65, intensity) * (1.0 - smoothstep(0.75, 1.0, intensity)) * step(0.68, rnd);

            float3 outRgb = mix(float3(sampled.rgb), voidCol, clamp(dissolveMask * 0.78, 0.0, 0.85));
            outRgb = mix(outRgb, sparkCol, clamp(sparkEdge * 0.65, 0.0, 0.70));
            float outA = max(float(sampled.a), dissolveMask * 0.88);
            return half4(clamp(outRgb, float3(0.0), float3(1.0)), clamp(outA, 0.0, 1.0));
        }
    """

    /**
     * Pass 16 (EXTREME & MAX, API 33+): Bayangan Proyeksi Arah Cahaya dengan Contact-Hardening Penumbra (*Directional Shadow AGSL*).
     * Menghitung jarak ternormalisasi sepanjang sinar bayangan berlawanan sumber cahaya: inti bayangan (umbra)
     * tegas & gelap di dekat titik pijakan, lalu melembut & memudar halus (penumbra) seiring jarak proyeksi
     * serta ketinggian lompatan pemain/NPC.
     */
    const val DIRECTIONAL_SHADOW_AGSL: String = """
        uniform float2 iOrigin;
        uniform float2 iCastVec;
        uniform float2 iBaseRadii;
        uniform float iSoftness;
        uniform float iAlpha;
        uniform float3 iShadowTint;

        half4 main(float2 fragCoord) {
            float2 rel = fragCoord - iOrigin;
            float castLen = max(abs(iCastVec.x), 1.0);
            float castSign = iCastVec.x >= 0.0 ? 1.0 : -1.0;

            // Proyeksi posisi piksel sepanjang sumbu sinar bayangan [0..1] mulai dari pangkal kaki hingga ujung bayangan.
            float along = (rel.x * castSign) / castLen;
            float t = clamp(along, 0.0, 1.0);

            // Titik pijakan di belakang pangkal masih punya oklusi kontak elips sempit; di sepanjang sinar melebar halus.
            float rx = max(iBaseRadii.x, 1.5);
            float ry = max(iBaseRadii.y, 1.2);
            float penumbraExpand = 1.0 + t * (0.28 + iSoftness * 0.65);

            // Hitung jarak dari kapsul terarah (dari pangkal 0 ke ujung castVec.x).
            float clampedProjX = clamp(rel.x * castSign, -rx * 0.45, castLen) * castSign;
            float dx = (rel.x - clampedProjX) / max(rx * penumbraExpand, 1.0);
            float dy = (rel.y - iCastVec.y * t) / max(ry * penumbraExpand, 1.0);
            float dist = sqrt(dx * dx + dy * dy);

            // Contact hardening: tepi lebih tajam di pangkal kaki (t=0), lebih lembut di ujung jauh (t=1).
            float edgeSoft = clamp(0.22 + iSoftness * (0.25 + 0.55 * t), 0.14, 0.92);
            float mask = 1.0 - smoothstep(1.0 - edgeSoft, 1.0 + edgeSoft * 0.55, dist);

            // Oklusi kontak inti tepat di bawah kaki agar karakter terasa benar-benar menapak lantai.
            float contactDist = length(float2(rel.x / max(rx * 0.92, 1.0), rel.y / max(ry * 0.85, 1.0)));
            float contactCore = (1.0 - smoothstep(0.32, 1.02, contactDist)) * 0.42;

            // Redaman alami di sepanjang proyeksi menjauh dari pangkal bayangan.
            float lengthFalloff = mix(1.0, 0.52, smoothstep(0.08, 1.0, t));
            float alpha = clamp((mask * lengthFalloff + contactCore) * iAlpha, 0.0, 0.76);
            if (alpha <= 0.004) {
                return half4(0.0);
            }
            return half4(iShadowTint * alpha, alpha);
        }
    """

    /**
     * Pass 17 (EXTREME & MAX, API 33+): Genangan Air Hujan Interaktif HD (*Refined Rain Puddle AGSL*).
     * - Bentuk cekungan organik multi-lobus terkuantisasi piksel (*pixel-crisp organic shoreline*) dengan
     *   cincin tanah lembap (*soilWetness*) yang membasah lebih dulu & mengering lebih lama dari cermin air.
     * - Bibir cekungan recessed (garis bayangan dalam atas + meniskus kilau tepi) agar tampak menyatu ke tanah.
     * - 4 gelombang riak interferensi (*wave-packet crest + trough*) yang merefraksi pantulan langit, obor,
     *   kilat, serta riak kapiler angin secara real-time.
     */
    const val RAIN_PUDDLE_AGSL: String = """
        uniform float4 iRect;
        uniform float iTime;
        uniform float iWaterLevel;
        uniform float iSoilWetness;
        uniform float iSeed;
        uniform float iPixelSize;
        uniform float iWindPhase;
        uniform float iWindStrength;
        uniform float iPulseScale;
        uniform float3 iSkyReflectCol;
        uniform float3 iSkyHorizonCol;
        uniform float3 iTorchReflectCol;
        uniform float iTorchFactor;
        uniform float iLightningFlash;
        uniform float4 iRipple0;
        uniform float4 iRipple1;
        uniform float4 iRipple2;
        uniform float4 iRipple3;

        float evalWavePacket(float2 localPx, float4 rip, float px) {
            float strength = rip.w;
            if (strength <= 0.005) {
                return 0.0;
            }
            // Perspektif 2.5D: riak elips pipih secara vertikal.
            float2 d = float2(localPx.x - rip.x, (localPx.y - rip.y) * 3.6);
            float dist = length(d);
            float ringR = rip.z;
            float delta = dist - ringR;
            float bandW = max(px * 1.35, ringR * 0.14);
            float env = exp(-(delta * delta) / max(bandW * bandW * 2.0, 0.25));
            // Paket gelombang sinus: puncak terang (+) dan palung gelap (-) agar riak saling berinterferensi!
            float wave = cos((delta / max(bandW * 0.65, 0.5)) * 3.14159);
            return wave * env * strength;
        }

        half4 main(float2 fragCoord) {
            if (iSoilWetness <= 0.01 && iWaterLevel <= 0.01) {
                return half4(0.0);
            }
            float w = max(iRect.z - iRect.x, 1.0);
            float h = max(iRect.w - iRect.y, 1.0);
            if (fragCoord.x < iRect.x || fragCoord.x > iRect.z ||
                fragCoord.y < iRect.y || fragCoord.y > iRect.w) {
                return half4(0.0);
            }

            // Kuantisasi ringan ke grid piksel dunia agar tepi genangan menyatu dengan pixel art.
            float px = max(iPixelSize, 1.0);
            float2 snappedLocal = floor((fragCoord - iRect.xy) / px) * px + px * 0.5;
            float2 uv = float2(snappedLocal.x / w, snappedLocal.y / h);
            float2 centered = (uv - float2(0.5, 0.5)) * 2.0;

            // Bentuk genangan organik multi-lobus unik per seed (bukan elips simetris kaku).
            float lobe1 = 0.075 * sin(uv.x * 9.42 + iSeed * 1.7);
            float lobe2 = 0.048 * cos(uv.x * 18.84 - iSeed * 2.9);
            float lobe3 = 0.032 * sin(uv.x * 28.26 + uv.y * 5.0 + iSeed * 4.1);
            float asymShift = 0.055 * sin(iSeed * 3.3) * centered.x;
            float yShape = (centered.y - asymShift) * 1.08;
            float organicDist = length(float2(centered.x, yShape)) + lobe1 + lobe2 + lobe3;

            // 1. Cincin tanah basah/lembap (kapiler lebih lebar daripada cermin air dan mengering belakangan).
            float soilRadius = mix(0.68, 1.02, clamp(sqrt(max(iSoilWetness, 0.0001)), 0.0, 1.0));
            float soilMask = 1.0 - smoothstep(soilRadius - 0.16, soilRadius + 0.04, organicDist);

            // 2. Cekungan cermin air membesar secara cekung (r ~ sqrt(waterLevel)) saat hujan turun.
            float poolFill = clamp((iWaterLevel - 0.06) / 0.94, 0.0, 1.0);
            float waterRadius = mix(0.28, 0.89, sqrt(max(poolFill, 0.0001)));
            float waterMask = poolFill > 0.01
                ? (1.0 - smoothstep(waterRadius - 0.08, waterRadius + 0.02, organicDist))
                : 0.0;

            if (soilMask <= 0.005 && waterMask <= 0.005) {
                return half4(0.0);
            }

            // Tanah basah di tepi & dasar genangan (gelap alami mengikuti tanah/rumput).
            float3 wetSoilCol = float3(0.05, 0.07, 0.10);
            float soilAlpha = soilMask * clamp(0.14 + iSoilWetness * 0.28, 0.0, 0.44);

            if (waterMask <= 0.005) {
                return half4(wetSoilCol * soilAlpha, soilAlpha);
            }

            // 3. Evaluasi 4 gelombang riak interferensi + riak kapiler angin.
            float ripVal =
                evalWavePacket(snappedLocal, iRipple0, px) +
                evalWavePacket(snappedLocal, iRipple1, px) +
                evalWavePacket(snappedLocal, iRipple2, px) +
                evalWavePacket(snappedLocal, iRipple3, px);
            float ripGradX =
                evalWavePacket(snappedLocal + float2(px, 0.0), iRipple0, px) -
                evalWavePacket(snappedLocal - float2(px, 0.0), iRipple0, px) +
                evalWavePacket(snappedLocal + float2(px, 0.0), iRipple1, px) -
                evalWavePacket(snappedLocal - float2(px, 0.0), iRipple1, px);

            float t = iTime * max(iPulseScale, 0.0);
            float windShift = iWindPhase * (1.8 + iWindStrength * 2.2) * max(iPulseScale, 0.0);
            float capillary = sin(uv.x * 26.0 - windShift + uv.y * 9.0) * 0.5 +
                sin(uv.x * 43.0 + windShift * 0.7 - iSeed) * 0.5;
            float waveTilt = clamp(ripVal * 0.65 + ripGradX * 0.45 + capillary * (0.08 + iWindStrength * 0.12), -1.0, 1.0);

            // 4. Kedalaman semu & Fresnel: pinggir lebih transparan ke tanah gelap, tengah memantulkan langit & cakrawala.
            float edgeDepth = clamp((waterRadius - organicDist) / max(waterRadius, 0.1), 0.0, 1.0);
            float skyMix = clamp(0.32 + (1.0 - uv.y) * 0.48 + waveTilt * 0.22, 0.0, 1.0);
            float3 reflectedSky = mix(iSkyReflectCol, iSkyHorizonCol, skyMix);
            float3 waterBody = mix(wetSoilCol * 1.45, reflectedSky, clamp(0.42 + edgeDepth * 0.48, 0.0, 0.92));

            // 5. Garis bayangan bibir cekungan atas (recessed lip) + meniskus kilau tipis di tepi air.
            float topRecess = (1.0 - smoothstep(0.0, 0.28, uv.y)) * (1.0 - smoothstep(0.0, 0.35, edgeDepth));
            waterBody *= (1.0 - topRecess * 0.36);

            float meniscusRing = smoothstep(waterRadius - 0.16, waterRadius - 0.04, organicDist) *
                (1.0 - smoothstep(waterRadius - 0.04, waterRadius + 0.02, organicDist));
            float bottomGlint = smoothstep(0.45, 0.92, uv.y) * meniscusRing;

            // 6. Pantulan obor bergoyang & kilatan petir pada cermin air.
            float torchWave = 0.55 + 0.45 * sin(uv.x * 19.0 + t * 4.8 + waveTilt * 4.0);
            waterBody = mix(
                waterBody,
                iTorchReflectCol,
                clamp(iTorchFactor * (0.38 + 0.34 * torchWave) * edgeDepth, 0.0, 0.76)
            );

            // Puncak terang riak + palung gelap riak + kilau meniskus + petir.
            float crestHighlight = clamp(max(ripVal, 0.0) * 0.52 + bottomGlint * 0.34 + max(waveTilt, 0.0) * 0.12, 0.0, 0.72);
            float troughDarken = clamp(max(-ripVal, 0.0) * 0.26, 0.0, 0.28);
            waterBody = waterBody * (1.0 - troughDarken) + float3(0.88, 0.96, 1.0) * (crestHighlight + iLightningFlash * 0.42);

            float waterAlpha = waterMask * clamp(0.32 + poolFill * 0.48 + abs(ripVal) * 0.14, 0.0, 0.84);
            float outA = clamp(max(soilAlpha, waterAlpha), 0.0, 0.86);
            float blendToWater = clamp(waterAlpha / max(waterAlpha + soilAlpha * 0.55, 0.001), 0.0, 1.0);
            float3 outRgb = mix(wetSoilCol, clamp(waterBody, float3(0.0), float3(1.0)), blendToWater);
            return half4(outRgb * outA, outA);
        }
    """

    /**
     * Pass 18/23/30 (ULTRA/EXTREME/MAX, API 33+): Bayangan Volumetrik Sprite 2D RDR2-Style
     * (*Pure-2D Tier-Scaled Beer-Lambert Cone-Filtered Volumetric Sprite Shadow AGSL* — `BlendMode.MULTIPLY`).
     * - Murni koordinat 2D `(x, y)` tanpa variabel 3D `z` dengan kualitas bertingkat **ULTRA / EXTREME / MAX**:
     *   - **ULTRA (Tier 1):** 12-step Beer-Lambert cone filter 5-tap + ground strip AO halus.
     *   - **EXTREME (Tier 2):** 16-step + 2D Interleaved Gradient Noise (*IGN*) penumbra dithering &
     *     pergeseran kromatik inti umbra ke tepi penumbra hangat.
     *   - **MAX (Tier 3):** 20-step + **7-tap dual-ring wide penumbra cone** + *IGN dithering* +
     *     pergeseran kromatik penuh + *atmospheric crepuscular mist scatter* + penguatan *root contact AO*.
     * - Menghilangkan selubung abu-abu dengan `BlendMode.MULTIPLY` (`half4(finalRgb * outA, outA)`).
     * - *Soft platform edge feathering* (`iPlatformClip`) hanya diterapkan pada pita tanah (`groundDepth > 0.0`)
     *   sehingga bayangan volumetrik obor di udara/dinding Neraka tidak pernah terpotong garis kotak tajam.
     */
    const val VOLUMETRIC_2D_SPRITE_SHADOW_AGSL: String = """
        uniform shader iSprite;
        uniform float4 iSrcRect;
        uniform float4 iSpriteScreen;
        uniform float4 iLightVec;
        uniform float4 iLightMode;
        uniform float4 iShadowStyle;
        uniform float4 iPlatformClip;
        uniform float3 iAmbientRgb;
        uniform float4 iQualityParams;

        float ign(float2 p) {
            return fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715))));
        }

        float sampleSpriteTexel(float2 screenPt, float2 bMin, float2 bSize, float flipX) {
            float2 uv = (screenPt - bMin) / bSize;
            if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
                return 0.0;
            }
            if (flipX < 0.0) {
                uv.x = 1.0 - uv.x;
            }
            float2 maxTex = max(iSrcRect.zw - float2(0.5, 0.5), float2(0.5, 0.5));
            float2 localTex = clamp(uv * iSrcRect.zw, float2(0.5, 0.5), maxTex);
            return float(iSprite.eval(iSrcRect.xy + localTex).a);
        }

        half4 main(float2 fragCoord) {
            float baseAlpha = iShadowStyle.x;
            if (baseAlpha <= 0.004) {
                return half4(0.0);
            }

            float tier = iQualityParams.x;
            float ditherStrength = clamp(iQualityParams.y, 0.0, 1.0);
            float chromaShift = clamp(iQualityParams.z, 0.0, 1.0);
            float timeSec = iQualityParams.w;

            float groundY = iLightVec.w;
            float groundStripScale = max(iPlatformClip.w, 1.0);
            float groundDepth = fragCoord.y - groundY;
            if (groundDepth >= groundStripScale) {
                return half4(0.0);
            }

            float2 bMin = iSpriteScreen.xy;
            float2 bSize = max(iSpriteScreen.zw, float2(1.0, 1.0));
            float flipX = iLightMode.z;
            float excludeSelf = iLightMode.w;

            if (excludeSelf > 0.5 && groundDepth <= 0.0) {
                if (sampleSpriteTexel(fragCoord, bMin, bSize, flipX) > 0.15) {
                    return half4(0.0);
                }
            }

            float platClip = 1.0;
            if (groundDepth > 0.0) {
                float feather = max(iPlatformClip.z, 1.0);
                platClip = smoothstep(iPlatformClip.x, iPlatformClip.x + feather, fragCoord.x) *
                    (1.0 - smoothstep(iPlatformClip.y - feather, iPlatformClip.y, fragCoord.x));
                if (platClip <= 0.004) {
                    return half4(0.0);
                }
            }

            float2 traceOrigin = groundDepth > 0.0 ? float2(fragCoord.x, groundY) : fragCoord;
            float maxCastLen = max(iLightVec.z, 1.0);
            float isRadial = iLightMode.x;
            float minS = max(iLightMode.y, 0.0);
            float softness = clamp(iShadowStyle.y, 0.10, 0.95);
            float worldScale = max(iShadowStyle.w, 0.25);

            float2 rd;
            float tExitMax = maxCastLen;
            float lightRangeFade = 1.0;

            if (isRadial > 0.5) {
                float2 toP = traceOrigin - iLightVec.xy;
                float distP = length(toP);
                if (distP <= max(minS, 2.0)) {
                    return half4(0.0);
                }
                rd = -toP / distP;
                tExitMax = min(maxCastLen, max(distP - 2.0, 0.0));
                float lightRadius = max(iShadowStyle.z, 16.0);
                lightRangeFade = 1.0 - smoothstep(lightRadius * 0.45, lightRadius * 1.08, distP);
                if (lightRangeFade <= 0.004) {
                    return half4(0.0);
                }
            } else {
                float2 dir = iLightVec.xy;
                float dirLen = length(dir);
                rd = dirLen > 1e-4 ? (-dir / dirLen) : float2(0.0, -1.0);
            }

            float maxConeCap = tier >= 2.5 ? 54.0 * worldScale : (tier >= 1.5 ? 34.0 * worldScale : 10.0 * worldScale);
            float minCone = tier >= 2.5 ? 6.2 * worldScale : (tier >= 1.5 ? 4.5 * worldScale : 1.4 * worldScale);
            float coneSlope = tier >= 2.5 ? (0.105 + softness * 0.215) : (tier >= 1.5 ? (0.075 + softness * 0.155) : (0.018 + softness * 0.040));
            float maxConeR = min(maxConeCap, max(minCone, maxCastLen * coneSlope + minCone));
            float padScale = tier >= 2.5 ? 1.20 : 1.0;
            float2 boxMin = bMin - float2(maxConeR * padScale, maxConeR * padScale);
            float2 boxMax = bMin + bSize + float2(maxConeR * padScale, maxConeR * padScale);
            float2 safeRd = float2(
                abs(rd.x) > 1e-4 ? rd.x : (rd.x >= 0.0 ? 1e-4 : -1e-4),
                abs(rd.y) > 1e-4 ? rd.y : (rd.y >= 0.0 ? 1e-4 : -1e-4)
            );
            float2 t0 = (boxMin - traceOrigin) / safeRd;
            float2 t1 = (boxMax - traceOrigin) / safeRd;
            float2 tNear2 = min(t0, t1);
            float2 tFar2 = max(t0, t1);
            float tEnter = max(max(tNear2.x, tNear2.y), minS);
            float tExit = min(min(tFar2.x, tFar2.y), tExitMax);
            if (tExit <= tEnter) {
                return half4(0.0);
            }

            int stepCount = tier >= 2.5 ? 18 : (tier >= 1.5 ? 6 : 5);
            float invSteps = 1.0 / float(stepCount);
            float ds = (tExit - tEnter) * invSteps;
            float lambda = 12.0 * worldScale;
            float2 perp = float2(-rd.y, rd.x);
            float jitter = (ign(fragCoord) - 0.5) * ditherStrength;
            float tau = 0.0;
            float weightSum = 0.0;
            float totalWeight = 0.0;

            for (int i = 0; i < 18; i++) {
                if (i >= stepCount) {
                    break;
                }
                float u = clamp((float(i) + 0.5 + jitter) * invSteps, 0.0, 1.0);
                float s = mix(tEnter, tExit, u);
                float2 pt = traceOrigin + rd * s;
                float coneR = min(maxConeR, s * coneSlope + minCone);

                float a = 0.0;
                if (tier >= 2.5) {
                    float alongBlur = min(ds * 0.34, coneR * 0.72);
                    float tap0 = sampleSpriteTexel(pt, bMin, bSize, flipX);
                    float tap1 = sampleSpriteTexel(pt + perp * coneR, bMin, bSize, flipX);
                    float tap2 = sampleSpriteTexel(pt - perp * coneR, bMin, bSize, flipX);
                    float tap3 = sampleSpriteTexel(pt + rd * alongBlur + perp * (coneR * 0.45), bMin, bSize, flipX);
                    float tap4 = sampleSpriteTexel(pt - rd * alongBlur - perp * (coneR * 0.45), bMin, bSize, flipX);
                    a = tap0 * 0.34 + (tap1 + tap2) * 0.21 + (tap3 + tap4) * 0.12;
                    float wideR = min(maxConeR * padScale, coneR * 1.55);
                    float tap5 = sampleSpriteTexel(pt + perp * wideR, bMin, bSize, flipX);
                    float tap6 = sampleSpriteTexel(pt - perp * wideR, bMin, bSize, flipX);
                    a = a * 0.76 + (tap5 + tap6) * 0.12;
                } else if (tier >= 1.5) {
                    float tap0 = sampleSpriteTexel(pt, bMin, bSize, flipX);
                    float tap1 = sampleSpriteTexel(pt + perp * coneR, bMin, bSize, flipX);
                    float tap2 = sampleSpriteTexel(pt - perp * coneR, bMin, bSize, flipX);
                    a = tap0 * 0.50 + (tap1 + tap2) * 0.25;
                } else {
                    a = sampleSpriteTexel(pt, bMin, bSize, flipX);
                }

                if (a > 0.004) {
                    tau += a * (ds / lambda);
                    weightSum += a * s;
                    totalWeight += a;
                }
            }

            if (tau <= 0.004 || totalWeight <= 0.004) {
                return half4(0.0);
            }

            float hitS = clamp(weightSum / totalWeight, 0.0, maxCastLen);
            float normDist = clamp(hitS / maxCastLen, 0.0, 1.0);
            float occ = smoothstep(0.03, 0.76, 1.0 - exp(-tau));
            float coreDarkness = exp(-normDist * 1.80);
            float safeD = max(normDist, 0.0001);
            float midBodyGrad = mix(1.0, 0.28, pow(safeD, 0.76));
            float distGrad = clamp(midBodyGrad * 0.64 + coreDarkness * 0.48, 0.0, 1.18);

            float airWeight = tier >= 2.5 ? 1.02 : (tier >= 1.5 ? 0.94 : 0.62);
            float floorWeight = tier >= 2.5 ? 1.56 : (tier >= 1.5 ? 1.48 : 0.90);
            float surfaceWeight = 0.0;
            if (groundDepth > 0.0) {
                float gf = clamp(groundDepth / groundStripScale, 0.0, 1.0);
                surfaceWeight = floorWeight * (1.0 - smoothstep(0.18, 1.0, gf)) *
                    (1.0 - smoothstep(0.74, 1.0, normDist));
                if (tier >= 1.5) {
                    float rootBoost = tier >= 2.5 ? 0.48 : 0.32;
                    float rootAo = (1.0 - smoothstep(0.0, 0.34, gf)) * (1.0 - smoothstep(0.0, 0.35, normDist));
                    surfaceWeight += rootAo * occ * rootBoost;
                }
            } else {
                surfaceWeight = airWeight * (1.0 - smoothstep(0.58, 1.0, normDist));
                if (tier >= 2.5 && isRadial < 0.5 && (bSize.y / worldScale) >= 140.0) {
                    float2 boxCenter = bMin + bSize * 0.5;
                    float rayCoord = dot(fragCoord - boxCenter, perp) / worldScale;
                    float ribbon = 0.5 + 0.5 * sin(rayCoord * 0.145 + 0.4 + timeSec * 0.12) * cos(rayCoord * 0.062);
                    float shaftCarve = 0.54 + 0.46 * smoothstep(0.18, 0.85, ribbon);
                    float carveBlend = smoothstep(0.08, 0.45, normDist);
                    surfaceWeight *= mix(1.0, shaftCarve, carveBlend);
                }
            }

            float maxOutA = tier >= 2.5 ? 0.88 : (tier >= 1.5 ? 0.84 : 0.68);
            float outA = clamp(occ * distGrad * surfaceWeight * platClip * lightRangeFade * baseAlpha, 0.0, maxOutA);
            if (outA <= 0.004) {
                return half4(0.0);
            }

            float penumbraFrac = clamp(normDist * 0.60 + (1.0 - occ) * 0.55, 0.0, 1.0);
            float3 coreRgb = clamp(iAmbientRgb * float3(0.78, 0.84, 0.96), float3(0.06, 0.06, 0.08), float3(1.0));
            float3 edgeRgb = clamp(iAmbientRgb * float3(1.24, 1.15, 1.02) + float3(0.05, 0.03, 0.01), float3(0.10), float3(1.0));
            float3 finalRgb = mix(iAmbientRgb, mix(coreRgb, edgeRgb, penumbraFrac), chromaShift);
            return half4(finalRgb * outA, outA);
        }
    """

    /**
     * Pass 18/23 (ULTRA/EXTREME/MAX, API 33+): Bayangan Volumetrik Geometri Persegi Panjang 2D
     * (*Pure-2D Tier-Scaled Analytic SDF Box Volumetric Shadow AGSL* — `BlendMode.MULTIPLY`).
     * - Murni koordinat 2D `(x, y)` untuk booth melayang Neraka, pedestal DirtLock, dermaga, rak pancing, & meja makan.
     * - Skalabel per tier (`8/12/16` langkah SDF Beer-Lambert + *IGN dithering* + *chromatic penumbra shift* +
     *   *ground contact AO boost* pada EXTREME & MAX).
     */
    const val VOLUMETRIC_2D_BOX_SHADOW_AGSL: String = """
        uniform float4 iBoxRect;
        uniform float4 iLightVec;
        uniform float4 iLightMode;
        uniform float4 iShadowStyle;
        uniform float4 iPlatformClip;
        uniform float3 iAmbientRgb;
        uniform float4 iQualityParams;

        float ign(float2 p) {
            return fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715))));
        }

        half4 main(float2 fragCoord) {
            float baseAlpha = iShadowStyle.x;
            if (baseAlpha <= 0.004) {
                return half4(0.0);
            }

            float tier = iQualityParams.x;
            float ditherStrength = clamp(iQualityParams.y, 0.0, 1.0);
            float chromaShift = clamp(iQualityParams.z, 0.0, 1.0);

            float groundY = iLightVec.w;
            float groundStripScale = max(iPlatformClip.w, 1.0);
            float groundDepth = fragCoord.y - groundY;
            if (groundDepth >= groundStripScale) {
                return half4(0.0);
            }

            float2 bMin = iBoxRect.xy;
            float2 bSize = max(iBoxRect.zw, float2(1.0, 1.0));
            float2 bMax = bMin + bSize;
            float excludeSelf = iLightMode.w;

            if (excludeSelf > 0.5 && groundDepth <= 0.0) {
                if (fragCoord.x >= bMin.x && fragCoord.x <= bMax.x &&
                    fragCoord.y >= bMin.y && fragCoord.y <= bMax.y
                ) {
                    return half4(0.0);
                }
            }

            float platClip = 1.0;
            if (groundDepth > 0.0) {
                float feather = max(iPlatformClip.z, 1.0);
                platClip = smoothstep(iPlatformClip.x, iPlatformClip.x + feather, fragCoord.x) *
                    (1.0 - smoothstep(iPlatformClip.y - feather, iPlatformClip.y, fragCoord.x));
                if (platClip <= 0.004) {
                    return half4(0.0);
                }
            }

            float2 traceOrigin = groundDepth > 0.0 ? float2(fragCoord.x, groundY) : fragCoord;
            float maxCastLen = max(iLightVec.z, 1.0);
            float isRadial = iLightMode.x;
            float minS = max(iLightMode.y, 0.0);
            float softness = clamp(iShadowStyle.y, 0.10, 0.95);
            float worldScale = max(iShadowStyle.w, 0.25);

            float2 rd;
            float tExitMax = maxCastLen;
            float lightRangeFade = 1.0;

            if (isRadial > 0.5) {
                float2 toP = traceOrigin - iLightVec.xy;
                float distP = length(toP);
                if (distP <= max(minS, 2.0)) {
                    return half4(0.0);
                }
                rd = -toP / distP;
                tExitMax = min(maxCastLen, max(distP - 2.0, 0.0));
                float lightRadius = max(iShadowStyle.z, 16.0);
                lightRangeFade = 1.0 - smoothstep(lightRadius * 0.42, lightRadius * 1.08, distP);
                if (lightRangeFade <= 0.004) {
                    return half4(0.0);
                }
            } else {
                float2 dir = iLightVec.xy;
                float dirLen = length(dir);
                rd = dirLen > 1e-4 ? (-dir / dirLen) : float2(0.0, -1.0);
            }

            float maxBlurCap = tier >= 2.5 ? 54.0 * worldScale : (tier >= 1.5 ? 34.0 * worldScale : 10.0 * worldScale);
            float minBlur = tier >= 2.5 ? 6.2 * worldScale : (tier >= 1.5 ? 4.5 * worldScale : 1.4 * worldScale);
            float blurSlope = tier >= 2.5 ? (0.105 + softness * 0.215) : (tier >= 1.5 ? (0.075 + softness * 0.155) : (0.018 + softness * 0.040));
            float maxBlurR = min(maxBlurCap, max(minBlur, maxCastLen * blurSlope + minBlur));
            float padScale = tier >= 2.5 ? 1.20 : 1.0;
            float2 boxMin = bMin - float2(maxBlurR * padScale, maxBlurR * padScale);
            float2 boxMax = bMax + float2(maxBlurR * padScale, maxBlurR * padScale);
            float2 safeRd = float2(
                abs(rd.x) > 1e-4 ? rd.x : (rd.x >= 0.0 ? 1e-4 : -1e-4),
                abs(rd.y) > 1e-4 ? rd.y : (rd.y >= 0.0 ? 1e-4 : -1e-4)
            );
            float2 t0 = (boxMin - traceOrigin) / safeRd;
            float2 t1 = (boxMax - traceOrigin) / safeRd;
            float2 tNear2 = min(t0, t1);
            float2 tFar2 = max(t0, t1);
            float tEnter = max(max(tNear2.x, tNear2.y), minS);
            float tExit = min(min(tFar2.x, tFar2.y), tExitMax);
            if (tExit <= tEnter) {
                return half4(0.0);
            }

            float2 boxHalf = bSize * 0.5;
            float2 boxCenter = bMin + boxHalf;
            int stepCount = tier >= 2.5 ? 16 : (tier >= 1.5 ? 7 : 4);
            float invSteps = 1.0 / float(stepCount);
            float ds = (tExit - tEnter) * invSteps;
            float lambda = 12.0 * worldScale;
            float jitter = (ign(fragCoord) - 0.5) * ditherStrength;
            float tau = 0.0;
            float weightSum = 0.0;
            float totalWeight = 0.0;

            for (int i = 0; i < 16; i++) {
                if (i >= stepCount) {
                    break;
                }
                float u = clamp((float(i) + 0.5 + jitter) * invSteps, 0.0, 1.0);
                float s = mix(tEnter, tExit, u);
                float2 pt = traceOrigin + rd * s;
                float blurR = min(maxBlurR * padScale, s * blurSlope + minBlur);
                float2 dBox = abs(pt - boxCenter) - boxHalf;
                float boxDist = length(max(dBox, float2(0.0, 0.0))) + min(max(dBox.x, dBox.y), 0.0);
                float a = 1.0 - smoothstep(-blurR * 0.22, blurR * 1.05, boxDist);

                if (a > 0.004) {
                    tau += a * (ds / lambda);
                    weightSum += a * s;
                    totalWeight += a;
                }
            }

            if (tau <= 0.004 || totalWeight <= 0.004) {
                return half4(0.0);
            }

            float hitS = clamp(weightSum / totalWeight, 0.0, maxCastLen);
            float normDist = clamp(hitS / maxCastLen, 0.0, 1.0);
            float occ = smoothstep(0.03, 0.76, 1.0 - exp(-tau));
            float coreDarkness = exp(-normDist * 1.80);
            float safeD = max(normDist, 0.0001);
            float midBodyGrad = mix(1.0, 0.28, pow(safeD, 0.76));
            float distGrad = clamp(midBodyGrad * 0.64 + coreDarkness * 0.48, 0.0, 1.18);

            float airWeight = tier >= 2.5 ? 1.02 : (tier >= 1.5 ? 0.94 : 0.62);
            float floorWeight = tier >= 2.5 ? 1.56 : (tier >= 1.5 ? 1.48 : 0.90);
            float surfaceWeight = 0.0;
            if (groundDepth > 0.0) {
                float gf = clamp(groundDepth / groundStripScale, 0.0, 1.0);
                surfaceWeight = floorWeight * (1.0 - smoothstep(0.18, 1.0, gf)) *
                    (1.0 - smoothstep(0.74, 1.0, normDist));
                if (tier >= 1.5) {
                    float rootBoost = tier >= 2.5 ? 0.48 : 0.32;
                    float rootAo = (1.0 - smoothstep(0.0, 0.34, gf)) * (1.0 - smoothstep(0.0, 0.35, normDist));
                    surfaceWeight += rootAo * occ * rootBoost;
                }
            } else {
                surfaceWeight = airWeight * (1.0 - smoothstep(0.58, 1.0, normDist));
            }

            float maxOutA = tier >= 2.5 ? 0.88 : (tier >= 1.5 ? 0.84 : 0.68);
            float outA = clamp(occ * distGrad * surfaceWeight * platClip * lightRangeFade * baseAlpha, 0.0, maxOutA);
            if (outA <= 0.004) {
                return half4(0.0);
            }

            float penumbraFrac = clamp(normDist * 0.60 + (1.0 - occ) * 0.55, 0.0, 1.0);
            float3 coreRgb = clamp(iAmbientRgb * float3(0.78, 0.84, 0.96), float3(0.06, 0.06, 0.08), float3(1.0));
            float3 edgeRgb = clamp(iAmbientRgb * float3(1.24, 1.15, 1.02) + float3(0.05, 0.03, 0.01), float3(0.10), float3(1.0));
            float3 finalRgb = mix(iAmbientRgb, mix(coreRgb, edgeRgb, penumbraFrac), chromaShift);
            return half4(finalRgb * outA, outA);
        }
    """

    /**
     * Pass 18 (khusus `MAX`, API 33+): Berkas Sinar Keemasan Krepuskular 2D RDR2-Style
     * (*Pure-2D Crepuscular Golden Sunbeams AGSL* — `BlendMode.SCREEN`).
     * - Murni koordinat 2D `(x, y)` tanpa variabel 3D `z`: merender berkas sinar matahari keemasan hangat
     *   yang menyelinap menembus sisi atas & celah kanopi Yggdrasil berdampingan dengan bayangan volumetrik
     *   biru-indigo, lalu mencium lembut rerumputan di bawahnya.
     * - Mengembalikan warna *premultiplied* (`half4(iBeamRgb * outA, outA)`) untuk `AndroidBlendMode.SCREEN`.
     */
    const val VOLUMETRIC_2D_SUNBEAM_AGSL: String = """
        uniform float4 iCanopyCenter;
        uniform float4 iRayParams;
        uniform float3 iBeamRgb;

        half4 main(float2 fragCoord) {
            float beamIntensity = clamp(iRayParams.z, 0.0, 0.85);
            if (beamIntensity <= 0.004) {
                return half4(0.0);
            }

            float worldScale = max(iCanopyCenter.z, 0.25);
            float groundY = iCanopyCenter.w;
            float groundFadeH = 22.0 * worldScale;
            if (fragCoord.y >= groundY + groundFadeH) {
                return half4(0.0);
            }

            float vFade = 1.0;
            if (fragCoord.y > groundY) {
                vFade = 1.0 - smoothstep(0.0, groundFadeH, fragCoord.y - groundY);
            }

            float2 dir = iRayParams.xy;
            float dl = length(dir);
            float2 u = dl > 1e-4 ? (dir / dl) : float2(0.56, 0.83);
            float2 perp = float2(-u.y, u.x);

            float2 rel = (fragCoord - iCanopyCenter.xy) / worldScale;
            float along = dot(rel, u);
            float perpC = dot(rel, perp);
            float timeSec = iRayParams.w;

            float corridor = smoothstep(-95.0, -15.0, along) * (1.0 - smoothstep(135.0, 310.0, along));
            float spanMask = 1.0 - smoothstep(65.0, 185.0, abs(perpC));
            if (corridor <= 0.004 || spanMask <= 0.004) {
                return half4(0.0);
            }

            float skyHeightW = 0.62 + 0.38 * smoothstep(groundY + 10.0, 12.0, fragCoord.y);
            float lane1 = smoothstep(0.28, 0.92, 0.5 + 0.5 * sin(-perpC * 0.145 - 0.4 + 3.14159265 + timeSec * 0.12));
            float lane2 = smoothstep(0.20, 0.95, 0.5 + 0.5 * cos(perpC * 0.055 + 0.8 - timeSec * 0.08));
            float sunSide = u.x >= 0.0 ? 1.0 : -1.0;
            float rimGraze = 1.0 - smoothstep(15.0, 95.0, abs(perpC + 48.0 * sunSide));
            float beamPattern = max(lane1 * 0.72 + lane2 * 0.28, rimGraze * 0.85);

            float shadowBreakMask = 0.48 + 0.52 * smoothstep(0.20, 0.88, 0.5 + 0.5 * cos(perpC * 0.145 + 0.4 + timeSec * 0.12));
            float outA = clamp(corridor * spanMask * shadowBreakMask * beamPattern * skyHeightW * vFade * beamIntensity, 0.0, 0.42);
            if (outA <= 0.004) {
                return half4(0.0);
            }
            return half4(iBeamRgb * outA, outA);
        }
    """

    /**
     * Pass 20 (API 33+): Pendaran Bilah Pedang Demon Sword Sejati (*Blade-Conformal Demon Sword Glow AGSL*).
     * - Mengisolasi piksel inti magma & rune merah-jingga **secara ketat hanya pada bilah Demon Sword**
     *   (tanpa menyentuh Excalibur, sayap malaikat, maupun wajah — 0 bola cahaya bulat!).
     * - Menghasilkan inti bilah pijar yang tajam plus aura api tipis 2-cincin yang memeluk kontur gerigi bilah
     *   dan tetap menyala dramatis menembus kegelapan malam.
     */
    const val DEMON_SWORD_GLOW_AGSL: String = """
        uniform shader iSprite;
        uniform float4 iSrcRect;
        uniform float4 iDstRect;
        uniform float4 iGlowParams;

        float evalDemonSwordMask(float2 localTex) {
            if (localTex.x < 12.0 || localTex.x > 60.0 || localTex.y < 89.0 || localTex.y > 119.0) {
                return 0.0;
            }
            float2 clamped = clamp(localTex, float2(0.5, 0.5), max(iSrcRect.zw - float2(0.5, 0.5), float2(0.5, 0.5)));
            half4 s = iSprite.eval(iSrcRect.xy + clamped);
            float a = float(s.a);
            if (a < 0.45) {
                return 0.0;
            }
            float3 rgb = float3(s.rgb) / max(a, 0.001);
            // Inti magma jingga-api (255,106,26) — ketat g <= 0.52 agar ujung emas sayap malaikat 100% dikecualikan.
            float isLava = step(0.88, rgb.r) * step(0.28, rgb.g) * (1.0 - step(0.52, rgb.g)) * (1.0 - step(0.20, rgb.b));
            // Rune & sisi crimson bilah Demon Sword (230,37,58 & 158,22,56).
            float isCrimson = step(0.56, rgb.r) * (1.0 - step(0.20, rgb.g)) * (1.0 - step(0.28, rgb.b)) *
                step(0.42, rgb.r - rgb.g) * 0.62;
            // Gigi api terang (255,168,52) ketat di bawah y >= 96 (jauh di bawah tepi bawah sayap malaikat).
            float isEmberLow = step(96.0, localTex.y) * step(0.92, rgb.r) *
                step(0.52, rgb.g) * (1.0 - step(0.70, rgb.g)) * (1.0 - step(0.24, rgb.b)) * 0.92;
            return max(isLava, max(isCrimson, isEmberLow));
        }

        half4 main(float2 fragCoord) {
            float flipX = iGlowParams.x;
            float t = iGlowParams.y;
            float strength = iGlowParams.z;
            float pulseScale = iGlowParams.w;
            if (strength <= 0.01) {
                return half4(0.0);
            }

            float2 dstSize = max(iDstRect.zw, float2(1.0, 1.0));
            float2 uv = (fragCoord - iDstRect.xy) / dstSize;
            if (flipX < 0.0) {
                uv.x = 1.0 - uv.x;
            }
            float2 localTex = uv * iSrcRect.zw;
            if (localTex.x < 4.0 || localTex.x > 68.0 || localTex.y < 80.0 || localTex.y > 125.0) {
                return half4(0.0);
            }

            float core = evalDemonSwordMask(localTex);

            // Cincin aura rapat 1 (radius 1.7 texel) — memeluk kontur bilah dengan pendaran jingga-api.
            float h1 = (
                evalDemonSwordMask(localTex + float2(1.70, 0.00)) +
                evalDemonSwordMask(localTex + float2(-1.70, 0.00)) +
                evalDemonSwordMask(localTex + float2(0.85, 1.47)) +
                evalDemonSwordMask(localTex + float2(-0.85, 1.47)) +
                evalDemonSwordMask(localTex + float2(0.85, -1.47)) +
                evalDemonSwordMask(localTex + float2(-0.85, -1.47))
            ) * (1.0 / 6.0);

            // Cincin aura luar lembut 2 (radius 3.6 texel) — kabut hellfire merah-crimson tipis tanpa bentuk bola.
            float h2 = (
                evalDemonSwordMask(localTex + float2(3.60, 0.00)) +
                evalDemonSwordMask(localTex + float2(-3.60, 0.00)) +
                evalDemonSwordMask(localTex + float2(0.00, 3.60)) +
                evalDemonSwordMask(localTex + float2(0.00, -3.60)) +
                evalDemonSwordMask(localTex + float2(2.55, 2.55)) +
                evalDemonSwordMask(localTex + float2(-2.55, 2.55)) +
                evalDemonSwordMask(localTex + float2(2.55, -2.55)) +
                evalDemonSwordMask(localTex + float2(-2.55, -2.55))
            ) * (1.0 / 8.0);

            if (core <= 0.005 && h1 <= 0.005 && h2 <= 0.005) {
                return half4(0.0);
            }

            float wave = pulseScale > 0.5
                ? (0.90 + 0.10 * sin(t * 4.2 + localTex.x * 0.22 - localTex.y * 0.18))
                : 1.0;
            float amp = strength * wave;

            float3 coreCol = float3(1.00, 0.68, 0.24) * core * 1.08;
            float3 innerCol = float3(1.00, 0.38, 0.06) * h1 * 0.88;
            float3 outerCol = float3(0.95, 0.13, 0.18) * h2 * 0.56;

            float3 rgb = clamp((coreCol + innerCol + outerCol) * amp, float3(0.0), float3(1.0));
            float outA = clamp((core * 0.92 + h1 * 0.72 + h2 * 0.48) * amp, 0.0, 0.96);
            return half4(rgb, outA);
        }
    """
}
