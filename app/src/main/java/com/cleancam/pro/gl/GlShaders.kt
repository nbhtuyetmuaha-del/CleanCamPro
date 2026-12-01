package com.cleancam.pro.gl

import android.opengl.GLES30

object GlShaders {

    const val PREVIEW_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec2 aPosition;
layout(location = 1) in vec2 aTexCoord;
uniform mat4 uTexMatrix;
uniform vec2 uCropScale;
out vec2 vTexCoord;
out vec2 vScreenUv;
void main() {
    gl_Position = vec4(aPosition, 0.0, 1.0);
    vScreenUv = aTexCoord;
    vec2 centered = (aTexCoord - 0.5) * uCropScale + 0.5;
    vec4 transformed = uTexMatrix * vec4(centered, 0.0, 1.0);
    vTexCoord = transformed.xy;
}
"""

    const val STILL_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec2 aPosition;
layout(location = 1) in vec2 aTexCoord;
uniform vec2 uCropScale;
uniform int uOrientation;
uniform int uMirror;
out vec2 vTexCoord;
out vec2 vScreenUv;
void main() {
    gl_Position = vec4(aPosition, 0.0, 1.0);
    vScreenUv = aTexCoord;
    vec2 uv = (aTexCoord - 0.5) * uCropScale + 0.5;
    if (uMirror == 1) {
        uv.x = 1.0 - uv.x;
    }
    vec2 sensorUv;
    if (uOrientation == 90) {
        sensorUv = vec2(uv.y, 1.0 - uv.x);
    } else if (uOrientation == 270) {
        sensorUv = vec2(1.0 - uv.y, uv.x);
    } else if (uOrientation == 180) {
        sensorUv = vec2(1.0 - uv.x, 1.0 - uv.y);
    } else {
        sensorUv = uv;
    }
    vTexCoord = sensorUv;
}
"""

    // Shared color science + Leica/iPhone filter pipeline used identically for Preview, Still, and Video
    private const val COLOR_SCIENCE_FUNCTIONS = """
uniform float uExposureOffset;
uniform float uShadowLift;
uniform float uSaturation;
uniform float uRedOrangeSat;
uniform float uWarmth;
uniform int uProfileMode;   // 0: CleanNatural, 1: PortraitSkin, 2: NeutralFlat, 3: CustomLUT
uniform int uFilterPreset;  // 0: Original, 1..3: Leica, 4..8: iPhone
uniform int uPixelHdrPlus;  // 0: Off, 1: Google Pixel-style Tone Mapping + Highlight Rolloff + Micro-Contrast
uniform highp sampler3D uLut3D;
uniform int uHasLut;
uniform float uLutSize;
uniform float uLutIntensity;

vec3 rgb2hsl(vec3 c) {
    float maxC = max(c.r, max(c.g, c.b));
    float minC = min(c.r, min(c.g, c.b));
    float l = (maxC + minC) * 0.5;
    float s = 0.0;
    float h = 0.0;
    float d = maxC - minC;
    if (d > 1e-5) {
        s = (l > 0.5) ? (d / (2.0 - maxC - minC)) : (d / (maxC + minC));
        if (maxC == c.r) {
            h = (c.g - c.b) / d + (c.g < c.b ? 6.0 : 0.0);
        } else if (maxC == c.g) {
            h = (c.b - c.r) / d + 2.0;
        } else {
            h = (c.r - c.g) / d + 4.0;
        }
        h /= 6.0;
    }
    return vec3(h, s, l);
}

float hue2rgb(float p, float q, float t) {
    if (t < 0.0) t += 1.0;
    if (t > 1.0) t -= 1.0;
    if (t < 1.0 / 6.0) return p + (q - p) * 6.0 * t;
    if (t < 0.5) return q;
    if (t < 2.0 / 3.0) return p + (q - p) * (2.0 / 3.0 - t) * 6.0;
    return p;
}

vec3 hsl2rgb(vec3 hsl) {
    if (hsl.y <= 1e-5) return vec3(hsl.z);
    float q = (hsl.z < 0.5) ? (hsl.z * (1.0 + hsl.y)) : (hsl.z + hsl.y - hsl.z * hsl.y);
    float p = 2.0 * hsl.z - q;
    return vec3(
        hue2rgb(p, q, hsl.x + 1.0 / 3.0),
        hue2rgb(p, q, hsl.x),
        hue2rgb(p, q, hsl.x - 1.0 / 3.0)
    );
}

vec3 applyShadowLiftCurve(vec3 rgb, float lift) {
    float luma = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
    if (lift <= 0.001) return rgb;
    float shadowWeight = pow(1.0 - smoothstep(0.0, 0.65, luma), 1.6);
    float toePin = smoothstep(0.0, 0.04, luma);
    float boost = 1.0 + lift * 0.58 * shadowWeight * toePin;
    return clamp(rgb * boost, 0.0, 1.0);
}

vec3 sampleCubeLut(vec3 rgb) {
    float scale = (uLutSize - 1.0) / uLutSize;
    float offset = 0.5 / uLutSize;
    vec3 lutCoord = clamp(rgb, 0.0, 1.0) * scale + offset;
    return texture(uLut3D, lutCoord).rgb;
}

vec3 applySCurveContrast(vec3 rgb, float strength) {
    vec3 curved = rgb * rgb * (3.0 - 2.0 * rgb);
    return mix(rgb, curved, strength);
}

vec3 adjustSat(vec3 rgb, float satFactor) {
    float luma = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
    return clamp(mix(vec3(luma), rgb, satFactor), 0.0, 1.0);
}

vec3 applyFilterPreset(vec3 rgb, vec2 screenUv, int preset) {
    if (preset == 0) return rgb;

    float radialDist = length((screenUv - 0.5) * vec2(1.0, 1.15));

    if (preset == 1) {
        // Leica Authentic: deep S-curve contrast, rich darks, restrained natural saturation, subtle vignette
        rgb = applySCurveContrast(rgb, 0.42);
        rgb = pow(rgb, vec3(1.06));
        rgb = adjustSat(rgb, 0.90);
        rgb.r = clamp(rgb.r * 1.015, 0.0, 1.0);
        rgb.b = clamp(rgb.b * 0.985, 0.0, 1.0);
        float vig = 1.0 - smoothstep(0.42, 0.98, radialDist) * 0.24;
        return clamp(rgb * vig, 0.0, 1.0);
    }
    if (preset == 2) {
        // Leica Vibrant: crisp depth + brighter vibrant color with skin protection
        rgb = applySCurveContrast(rgb, 0.28);
        rgb = clamp(rgb * 1.04, 0.0, 1.0);
        vec3 hsl = rgb2hsl(rgb);
        float distRed = min(abs(hsl.x - 0.03), 1.0 - abs(hsl.x - 0.03));
        float skinMask = 1.0 - smoothstep(0.04, 0.12, distRed);
        hsl.y = clamp(hsl.y * mix(1.18, 1.04, skinMask), 0.0, 1.0);
        return hsl2rgb(hsl);
    }
    if (preset == 3) {
        // Leica B&W Monochrome: high-contrast luminance with orange-red filter response + vignette
        float mono = dot(rgb, vec3(0.36, 0.52, 0.12));
        float c = mix(mono, mono * mono * (3.0 - 2.0 * mono), 0.58);
        float vig = 1.0 - smoothstep(0.46, 1.02, radialDist) * 0.20;
        return clamp(vec3(c * vig), 0.0, 1.0);
    }
    if (preset == 4) {
        // iPhone Vivid: luminous lift + lively saturation
        rgb = clamp(pow(rgb, vec3(0.94)) * 1.03, 0.0, 1.0);
        return adjustSat(rgb, 1.22);
    }
    if (preset == 5) {
        // iPhone Rich Contrast: deeper shadows, punchy midtones
        rgb = applySCurveContrast(rgb, 0.48);
        rgb = pow(rgb, vec3(1.08));
        return adjustSat(rgb, 1.08);
    }
    if (preset == 6) {
        // iPhone Warm: golden sunlight warmth
        rgb = applySCurveContrast(rgb, 0.16);
        rgb.r = clamp(rgb.r + 0.055, 0.0, 1.0);
        rgb.g = clamp(rgb.g + 0.015, 0.0, 1.0);
        rgb.b = clamp(rgb.b - 0.055, 0.0, 1.0);
        return adjustSat(rgb, 1.04);
    }
    if (preset == 7) {
        // iPhone Cool: crisp blue-tinted modern neutral
        rgb = applySCurveContrast(rgb, 0.16);
        rgb.r = clamp(rgb.r - 0.045, 0.0, 1.0);
        rgb.g = clamp(rgb.g + 0.010, 0.0, 1.0);
        rgb.b = clamp(rgb.b + 0.060, 0.0, 1.0);
        return adjustSat(rgb, 1.02);
    }
    if (preset == 8) {
        // iPhone Dramatic: cinematic high contrast, toned-down saturation
        rgb = applySCurveContrast(rgb, 0.55);
        rgb = pow(rgb, vec3(1.07));
        return adjustSat(rgb, 0.78);
    }
    return rgb;
}

vec3 applyPixelHdrTone(vec3 rgb) {
    // Google Pixel-style dynamic range tone mapping:
    // 1) Crisp deep contrast + clean lifted shadows without muddying blacks
    float luma = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
    float shadowLift = 1.0 + 0.24 * pow(1.0 - smoothstep(0.0, 0.45, luma), 1.8) * smoothstep(0.0, 0.03, luma);
    rgb = clamp(rgb * shadowLift, 0.0, 1.0);

    // 2) Soft highlight shoulder compression above 0.75 so bright phone backs & skies keep detail
    vec3 over = max(rgb - 0.75, vec3(0.0));
    rgb = min(rgb, 0.75) + over / (1.0 + over * 2.2);

    // 3) Subtle Pixel cool-neutral white point & punchy micro-contrast S-curve
    rgb = applySCurveContrast(rgb, 0.22);
    rgb.r = clamp(rgb.r * 0.992, 0.0, 1.0);
    rgb.b = clamp(rgb.b * 1.012, 0.0, 1.0);
    return clamp(rgb, 0.0, 1.0);
}

vec3 applyCleanColorPipeline(vec3 rgb, vec2 screenUv) {
    rgb = clamp(rgb * exp2(uExposureOffset), 0.0, 1.0);
    rgb = applyShadowLiftCurve(rgb, uShadowLift);

    if (uPixelHdrPlus == 1) {
        rgb = applyPixelHdrTone(rgb);
    }

    if (abs(uWarmth) > 0.001) {
        rgb.r = clamp(rgb.r + uWarmth * 0.06, 0.0, 1.0);
        rgb.b = clamp(rgb.b - uWarmth * 0.06, 0.0, 1.0);
    }

    if (uProfileMode != 2) {
        vec3 hsl = rgb2hsl(rgb);
        float distRed = min(abs(hsl.x - 0.03), 1.0 - abs(hsl.x - 0.03));
        float roMask = 1.0 - smoothstep(0.04, 0.12, distRed);
        float targetSat = uSaturation * mix(1.0, uRedOrangeSat, roMask);

        if (uProfileMode == 1 && roMask > 0.1) {
            hsl.z = clamp(hsl.z + 0.018 * roMask * (1.0 - hsl.z), 0.0, 1.0);
        }
        hsl.y = clamp(hsl.y * targetSat, 0.0, 1.0);
        rgb = hsl2rgb(hsl);
    }

    if (uHasLut == 1 && uLutIntensity > 0.001) {
        vec3 lutColor = sampleCubeLut(rgb);
        rgb = mix(rgb, lutColor, clamp(uLutIntensity, 0.0, 1.0));
    }

    rgb = applyFilterPreset(rgb, screenUv, uFilterPreset);
    return clamp(rgb, 0.0, 1.0);
}
"""

    const val PREVIEW_FRAGMENT_SHADER = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
in vec2 vTexCoord;
in vec2 vScreenUv;
uniform samplerExternalOES uTexture;
out vec4 fragColor;
$COLOR_SCIENCE_FUNCTIONS
void main() {
    vec3 rgb = texture(uTexture, vTexCoord).rgb;
    fragColor = vec4(applyCleanColorPipeline(rgb, vScreenUv), 1.0);
}
"""

    const val STILL_YUV_FRAGMENT_SHADER = """#version 300 es
precision highp float;
in vec2 vTexCoord;
in vec2 vScreenUv;
uniform sampler2D uTexY;
uniform sampler2D uTexU;
uniform sampler2D uTexV;
out vec4 fragColor;
$COLOR_SCIENCE_FUNCTIONS
void main() {
    float y = texture(uTexY, vTexCoord).r;
    if (uPixelHdrPlus == 1) {
        vec2 ts = vec2(1.0) / vec2(textureSize(uTexY, 0));
        float yAvg = (
            texture(uTexY, vTexCoord + vec2(ts.x * 2.0, 0.0)).r +
            texture(uTexY, vTexCoord - vec2(ts.x * 2.0, 0.0)).r +
            texture(uTexY, vTexCoord + vec2(0.0, ts.y * 2.0)).r +
            texture(uTexY, vTexCoord - vec2(0.0, ts.y * 2.0)).r
        ) * 0.25;
        // Pixel Clarity: enhance crisp micro-contrast without edge haloing
        float detail = clamp(y - yAvg, -0.08, 0.08);
        y = clamp(y + detail * 0.35, 0.0, 1.0);
    }
    float u = texture(uTexU, vTexCoord).r - 0.5;
    float v = texture(uTexV, vTexCoord).r - 0.5;
    vec3 rgb;
    rgb.r = y + 1.402 * v;
    rgb.g = y - 0.344136 * u - 0.714136 * v;
    rgb.b = y + 1.772 * u;
    rgb = clamp(rgb, 0.0, 1.0);
    fragColor = vec4(applyCleanColorPipeline(rgb, vScreenUv), 1.0);
}
"""

    fun uploadLut3DTexture(texId: Int, lut: CubeLutData) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, texId)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
        lut.rgbaBytes.rewind()
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D,
            0,
            GLES30.GL_RGBA8,
            lut.size,
            lut.size,
            lut.size,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            lut.rgbaBytes
        )
    }

    fun compileProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSrc)
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vs)
        GLES30.glAttachShader(program, fs)
        GLES30.glLinkProgram(program)

        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(program)
            GLES30.glDeleteProgram(program)
            error("GL program link failed: $log")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return program
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            error("GL shader compile failed: $log")
        }
        return shader
    }
}
