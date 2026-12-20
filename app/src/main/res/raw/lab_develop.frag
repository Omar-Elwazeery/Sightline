#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uSource;
uniform sampler2D uCurves;      // 1024x1 RGBA packed (R=rgb, G=r, B=g, A=b)
uniform highp sampler3D uLut;

uniform float uLookIntensity;
uniform float uExposure;      // EV stops
uniform float uContrast;      // -1..+1
uniform float uHighlights;    // -1..+1
uniform float uShadows;       // -1..+1
uniform float uWhites;        // -1..+1
uniform float uBlacks;        // -1..+1
uniform vec2 uWbTempTint;     // x=temp, y=tint
uniform float uVibrance;
uniform float uSaturation;
uniform float uFade;          // 0..1 matte print lift
uniform vec3 uCalHue;         // R, G, B primary hue shifts (-1..+1)
uniform vec3 uCalSat;         // R, G, B primary sat deltas (-1..+1)
uniform vec4 uHslH[2];        // 8 bands packed into two vec4
uniform vec4 uHslS[2];
uniform vec4 uHslL[2];
uniform vec4 uGradeShadow;    // rgb + lum
uniform vec4 uGradeMid;
uniform vec4 uGradeHigh;
uniform float uGradeBalance;

float srgbToLin(float c) {
    return c <= 0.04045 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4);
}

float linToSrgb(float c) {
    float x = max(c, 0.0);
    return x <= 0.0031308 ? x * 12.92 : 1.055 * pow(x, 1.0 / 2.4) - 0.055;
}

vec3 rgb2hsl(vec3 c) {
    float mx = max(c.r, max(c.g, c.b));
    float mn = min(c.r, min(c.g, c.b));
    float l = (mx + mn) * 0.5;
    float d = mx - mn;
    if (d < 1e-5) return vec3(0.0, 0.0, l);
    float s = l > 0.5 ? d / (2.0 - mx - mn) : d / (mx + mn);
    float h;
    if (mx == c.r) h = (c.g - c.b) / d + (c.g < c.b ? 6.0 : 0.0);
    else if (mx == c.g) h = (c.b - c.r) / d + 2.0;
    else h = (c.r - c.g) / d + 4.0;
    return vec3(h / 6.0, s, l);
}

float hue2rgb(float p, float q, float t) {
    float tt = fract(t);
    if (tt < 1.0 / 6.0) return p + (q - p) * 6.0 * tt;
    if (tt < 0.5) return q;
    if (tt < 2.0 / 3.0) return p + (q - p) * (2.0 / 3.0 - tt) * 6.0;
    return p;
}

vec3 hsl2rgb(vec3 hsl) {
    if (hsl.y < 1e-5) return vec3(hsl.z);
    float q = hsl.z < 0.5 ? hsl.z * (1.0 + hsl.y) : hsl.z + hsl.y - hsl.z * hsl.y;
    float p = 2.0 * hsl.z - q;
    return vec3(
        hue2rgb(p, q, hsl.x + 1.0 / 3.0),
        hue2rgb(p, q, hsl.x),
        hue2rgb(p, q, hsl.x - 1.0 / 3.0)
    );
}

float bandWeight(float hueDeg, float centerDeg) {
    float diff = abs(mod(hueDeg - centerDeg + 540.0, 360.0) - 180.0);
    return clamp(1.0 - diff / 45.0, 0.0, 1.0);
}

void main() {
    vec4 src = texture(uSource, vTexCoord);
    vec3 lin = vec3(srgbToLin(src.r), srgbToLin(src.g), srgbToLin(src.b));

    // 1. Exposure, White Balance & White-Preserving Primary Calibration in linear space
    lin *= pow(2.0, uExposure);
    vec3 wbGain = vec3(
        1.0 + uWbTempTint.x * 0.18 + uWbTempTint.y * 0.06,
        1.0 - uWbTempTint.y * 0.12,
        1.0 - uWbTempTint.x * 0.18 + uWbTempTint.y * 0.06
    );
    lin = max(lin * wbGain, vec3(0.0));

    vec3 h = uCalHue * 0.22;
    vec3 s = uCalSat * 0.18;
    vec3 rowR = vec3(1.0 + s.r, -h.r * 0.5 - s.r * 0.5, h.b * 0.5 - s.r * 0.5);
    vec3 rowG = vec3(h.r * 0.5 - s.g * 0.5, 1.0 + s.g, -h.b * 0.5 - s.g * 0.5);
    vec3 rowB = vec3(-h.r * 0.5 - s.b * 0.5, h.g * 0.5 - s.b * 0.5, 1.0 + s.b);
    rowR /= max(0.1, rowR.x + rowR.y + rowR.z);
    rowG /= max(0.1, rowG.x + rowG.y + rowG.z);
    rowB /= max(0.1, rowB.x + rowB.y + rowB.z);
    lin = max(vec3(dot(rowR, lin), dot(rowG, lin), dot(rowB, lin)), vec3(0.0));

    vec3 rgb = clamp(vec3(linToSrgb(lin.r), linToSrgb(lin.g), linToSrgb(lin.b)), 0.0, 1.0);

    // 2. Shadows, Highlights, Whites, Blacks, Contrast & Matte Print Fade
    float luma = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
    float shadowMask = pow(1.0 - luma, 2.0);
    float highMask = pow(luma, 2.0);
    rgb += uShadows * 0.25 * shadowMask;
    rgb += uHighlights * 0.25 * highMask;
    rgb += uWhites * 0.15 * smoothstep(0.65, 1.0, luma);
    rgb += uBlacks * 0.15 * (1.0 - smoothstep(0.0, 0.35, luma));
    rgb = clamp(rgb, 0.0, 1.0);

    float k = 1.0 + uContrast * 0.55;
    rgb = clamp((rgb - 0.5) * k + 0.5, 0.0, 1.0);

    if (uFade > 0.001) {
        rgb = clamp(rgb * (1.0 - uFade * 0.22) + vec3(uFade * 0.14), 0.0, 1.0);
    }

    // 3. 4-Channel 1024-sample Tone Curves
    rgb.r = texture(uCurves, vec2(rgb.r, 0.5)).r;
    rgb.g = texture(uCurves, vec2(rgb.g, 0.5)).r;
    rgb.b = texture(uCurves, vec2(rgb.b, 0.5)).r;
    rgb.r = texture(uCurves, vec2(rgb.r, 0.5)).g;
    rgb.g = texture(uCurves, vec2(rgb.g, 0.5)).b;
    rgb.b = texture(uCurves, vec2(rgb.b, 0.5)).a;

    // 4. 8-Band HSL Selective Mixer
    vec3 hsl = rgb2hsl(rgb);
    if (hsl.y > 0.01) {
        float hDeg = hsl.x * 360.0;
        float centers[8] = float[8](0.0, 30.0, 60.0, 120.0, 180.0, 240.0, 285.0, 325.0);
        float dH = 0.0;
        float dS = 0.0;
        float dL = 0.0;
        for (int i = 0; i < 8; i++) {
            float w = bandWeight(hDeg, centers[i]);
            if (w > 0.0) {
                int idx = i / 4;
                int comp = i - idx * 4;
                float hv = comp == 0 ? uHslH[idx].x : (comp == 1 ? uHslH[idx].y : (comp == 2 ? uHslH[idx].z : uHslH[idx].w));
                float sv = comp == 0 ? uHslS[idx].x : (comp == 1 ? uHslS[idx].y : (comp == 2 ? uHslS[idx].z : uHslS[idx].w));
                float lv = comp == 0 ? uHslL[idx].x : (comp == 1 ? uHslL[idx].y : (comp == 2 ? uHslL[idx].z : uHslL[idx].w));
                dH += w * hv;
                dS += w * sv;
                dL += w * lv;
            }
        }
        hsl.x = fract(hsl.x + dH * (30.0 / 360.0));
        hsl.y = clamp(hsl.y * (1.0 + dS), 0.0, 1.0);
        hsl.z = clamp(hsl.z + dL * 0.25 * hsl.y, 0.0, 1.0);
        rgb = hsl2rgb(hsl);
    }

    // 5. Vibrance & Saturation
    float lum2 = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
    float maxC = max(rgb.r, max(rgb.g, rgb.b));
    float minC = min(rgb.r, min(rgb.g, rgb.b));
    float curSat = maxC - minC;
    float vibAmt = 1.0 + uVibrance * (1.0 - curSat) * 0.85;
    rgb = mix(vec3(lum2), rgb, vibAmt * (1.0 + uSaturation));
    rgb = clamp(rgb, 0.0, 1.0);

    // 6. 3-Way Color Grading (Shadows / Midtones / Highlights)
    float balLum = clamp(lum2 + uGradeBalance * 0.25, 0.0, 1.0);
    float wS = pow(1.0 - balLum, 2.0);
    float wH = pow(balLum, 2.0);
    float wM = clamp(1.0 - wS - wH, 0.0, 1.0);
    rgb += uGradeShadow.rgb * wS + uGradeMid.rgb * wM + uGradeHigh.rgb * wH;
    rgb += (uGradeShadow.a * wS + uGradeMid.a * wM + uGradeHigh.a * wH) * 0.2;
    rgb = clamp(rgb, 0.0, 1.0);

    // 7. Hardware trilinear 3D Oklab LUT lookup
    if (uLookIntensity > 0.001) {
        vec3 lutColor = texture(uLut, rgb * (32.0 / 33.0) + (0.5 / 33.0)).rgb;
        rgb = mix(rgb, lutColor, clamp(uLookIntensity, 0.0, 1.0));
    }

    fragColor = vec4(rgb, src.a);
}
