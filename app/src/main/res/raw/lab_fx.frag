#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uDeveloped;
uniform vec2 uTexelSize;
uniform float uSharpen;
uniform float uGrain;
uniform float uGrainSize;
uniform float uHalation;
uniform float uHalationRadius;
uniform float uBloom;
uniform float uLightLeak;
uniform vec2 uLeakPos;
uniform float uLeakWarmth;
uniform float uDustScratches;
uniform float uMotionBlur;
uniform float uMotionAngleRad;
uniform float uAberration;
uniform float uVignette;
uniform float uSeed;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec3 sampleAberrated(vec2 uv) {
    if (uAberration <= 0.001) return texture(uDeveloped, uv).rgb;
    vec2 d = uv - vec2(0.5);
    float r2 = dot(d, d);
    vec2 shift = d * (uAberration * 0.022 * r2);
    float r = texture(uDeveloped, clamp(uv + shift, 0.0, 1.0)).r;
    float g = texture(uDeveloped, uv).g;
    float b = texture(uDeveloped, clamp(uv - shift, 0.0, 1.0)).b;
    return vec3(r, g, b);
}

void main() {
    vec3 rgb = sampleAberrated(vTexCoord);

    // 1. Luminance-preserving 5-tap unsharp mask (applied before film grain!)
    if (uSharpen > 0.001) {
        vec3 n = texture(uDeveloped, clamp(vTexCoord + vec2(0.0, uTexelSize.y), 0.0, 1.0)).rgb;
        vec3 s = texture(uDeveloped, clamp(vTexCoord - vec2(0.0, uTexelSize.y), 0.0, 1.0)).rgb;
        vec3 e = texture(uDeveloped, clamp(vTexCoord + vec2(uTexelSize.x, 0.0), 0.0, 1.0)).rgb;
        vec3 w = texture(uDeveloped, clamp(vTexCoord - vec2(uTexelSize.x, 0.0), 0.0, 1.0)).rgb;
        vec3 blur = (n + s + e + w) * 0.25;
        float detail = dot(rgb - blur, vec3(0.2126, 0.7152, 0.0722));
        rgb = clamp(rgb + vec3(detail * uSharpen * 1.45), 0.0, 1.0);
    }

    // 2. Directional cine-shutter motion blur along uMotionAngleRad
    if (uMotionBlur > 0.001) {
        vec2 dir = vec2(cos(uMotionAngleRad), sin(uMotionAngleRad)) * (uMotionBlur * 0.013);
        vec3 acc = vec3(0.0);
        for (int i = -3; i <= 3; i++) {
            float t = float(i) / 3.0;
            acc += sampleAberrated(clamp(vTexCoord + dir * t, 0.0, 1.0));
        }
        rgb = acc / 7.0;
    }

    // 3. Highlight Bloom & Red-Orange Halation with adjustable radius
    if (uBloom > 0.001 || uHalation > 0.001) {
        vec3 glowAcc = vec3(0.0);
        float radius = mix(1.8, 11.0, clamp(uHalationRadius, 0.0, 1.0));
        vec2 offsets[8] = vec2[8](
            vec2(1.0, 0.0), vec2(-1.0, 0.0), vec2(0.0, 1.0), vec2(0.0, -1.0),
            vec2(0.707, 0.707), vec2(-0.707, 0.707), vec2(0.707, -0.707), vec2(-0.707, -0.707)
        );
        for (int i = 0; i < 8; i++) {
            vec3 sp = texture(uDeveloped, clamp(vTexCoord + offsets[i] * uTexelSize * radius, 0.0, 1.0)).rgb;
            float l = dot(sp, vec3(0.2126, 0.7152, 0.0722));
            float mask = smoothstep(0.72, 1.0, l);
            glowAcc += sp * mask;
        }
        glowAcc /= 8.0;
        rgb += glowAcc * (uBloom * 0.48);
        rgb += glowAcc * vec3(1.0, 0.28, 0.08) * (uHalation * 0.65);
    }

    // 4. Touch-positioned 35mm Back-door Light Leak with Warmth Spectrum
    if (uLightLeak > 0.001) {
        vec2 d = vTexCoord - uLeakPos;
        float dist = length(d * vec2(1.15, 0.85));
        float core = exp(-dist * 4.4);
        float ribbon = exp(-abs(d.x) * 11.5) * exp(-abs(d.y) * 1.9) * 0.62;
        vec3 coolCoral = vec3(1.0, 0.24, 0.36);
        vec3 classicAmber = vec3(1.0, 0.38, 0.10);
        vec3 warmGold = vec3(1.0, 0.76, 0.24);
        vec3 coreTint = uLeakWarmth < 0.5
            ? mix(coolCoral, classicAmber, uLeakWarmth * 2.0)
            : mix(classicAmber, warmGold, (uLeakWarmth - 0.5) * 2.0);
        vec3 ribTint = mix(vec3(1.0, 0.46, 0.22), vec3(1.0, 0.84, 0.36), uLeakWarmth);
        vec3 leak = clamp((coreTint * core + ribTint * ribbon) * uLightLeak * 0.94, 0.0, 1.0);
        rgb = 1.0 - (1.0 - rgb) * (1.0 - leak);
    }

    // 5. Procedural Film Dust & Emulsion Scratches
    if (uDustScratches > 0.001) {
        vec2 px = floor(vTexCoord / max(uTexelSize, vec2(1e-5)));
        float cell = hash12(floor(px * 0.22) + vec2(uSeed * 0.7, uSeed * 1.13));
        float dust = smoothstep(1.0 - uDustScratches * 0.0032, 1.0, cell);
        rgb = mix(rgb, vec3(0.95, 0.92, 0.86), dust * 0.65);

        float colHash = hash12(vec2(floor(vTexCoord.x * 260.0), floor(uSeed)));
        float isScratch = step(1.0 - uDustScratches * 0.025, colHash);
        float yBand = smoothstep(0.15, 0.35, hash12(vec2(floor(vTexCoord.x * 260.0), floor(vTexCoord.y * 12.0) + uSeed)));
        rgb = mix(rgb, vec3(0.92, 0.88, 0.80), isScratch * yBand * 0.28 * uDustScratches);
    }

    // 6. Midtone-weighted procedural film grain
    if (uGrain > 0.001) {
        float lum = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
        float midWeight = 4.0 * lum * (1.0 - lum);
        vec2 grainCoord = floor(vTexCoord / max(uTexelSize, vec2(1e-5)) / mix(1.0, 2.2, uGrainSize));
        float n = (hash12(grainCoord + vec2(uSeed, uSeed * 0.37)) - 0.5) * 2.0;
        rgb += n * uGrain * 0.14 * (0.35 + 0.65 * midWeight);
    }

    // 7. Diagonal-normalized vignette
    if (uVignette > 0.001) {
        float dist = length(vTexCoord - vec2(0.5)) / 0.7071;
        float vig = clamp((dist - 0.52) / 0.48, 0.0, 1.0);
        rgb *= (1.0 - vig * vig * uVignette * 0.62);
    }

    fragColor = vec4(clamp(rgb, 0.0, 1.0), 1.0);
}
