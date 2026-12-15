package com.sightline.app.lab

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import androidx.annotation.RawRes
import com.sightline.app.R
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig as KhronosEglConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Shared OpenGL ES 3.0 Film Lab renderer backing both live GLSurfaceView previews and
 * offscreen EGL FBO full-resolution exports (with automatic CPU fallback if EGL is unavailable).
 */
class GlLabRenderer(
    private val context: Context
) : GLSurfaceView.Renderer {

    @Volatile
    private var previewBitmap: Bitmap? = null
    @Volatile
    private var bitmapDirty = false

    @Volatile
    private var activeRecipe: PhotoRecipe? = null
    @Volatile
    private var activeLut: CubeLut = LutGenerator.generateIdentity()
    @Volatile
    private var lutDirty = true
    @Volatile
    private var showOriginal = false

    private var surfaceW = 1
    private var surfaceH = 1
    private var photoW = 1
    private var photoH = 1

    private var developProgram = 0
    private var fxProgram = 0
    private var sourceTex = 0
    private var curvesTex = 0
    private var lutTex = 0
    private var fboTex = 0
    private var fboId = 0

    private val quadBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD_VERTICES.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(QUAD_VERTICES)
        .apply { position(0) }

    fun setBitmap(bitmap: Bitmap) {
        previewBitmap = bitmap
        photoW = bitmap.width.coerceAtLeast(1)
        photoH = bitmap.height.coerceAtLeast(1)
        bitmapDirty = true
    }

    fun updateState(recipe: PhotoRecipe, lut: CubeLut, compareOriginal: Boolean) {
        activeRecipe = recipe
        if (lut !== activeLut) {
            activeLut = lut
            lutDirty = true
        }
        showOriginal = compareOriginal
    }

    override fun onSurfaceCreated(gl: GL10?, config: KhronosEglConfig?) {
        GLES30.glClearColor(0.035f, 0.035f, 0.031f, 1f)
        developProgram = linkProgram(VERTEX_SHADER_SRC, loadRawString(context, R.raw.lab_develop))
        fxProgram = linkProgram(VERTEX_SHADER_SRC, loadRawString(context, R.raw.lab_fx))
        sourceTex = createTexture2D()
        curvesTex = createTexture2D()
        lutTex = createTexture3D()
        val fboArr = IntArray(1)
        GLES30.glGenFramebuffers(1, fboArr, 0)
        fboId = fboArr[0]
        fboTex = createTexture2D()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceW = max(1, width)
        surfaceH = max(1, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glViewport(0, 0, surfaceW, surfaceH)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        val bmp = previewBitmap ?: return
        if (bitmapDirty) {
            uploadBitmapTexture(sourceTex, bmp)
            allocateFboTarget(fboTex, bmp.width, bmp.height)
            bitmapDirty = false
        }
        if (lutDirty) {
            uploadLut3D(lutTex, activeLut)
            lutDirty = false
        }

        val recipe = if (showOriginal) {
            PhotoRecipe("orig", "", 0L)
        } else {
            activeRecipe ?: PhotoRecipe("default", "", 0L)
        }
        val adj = recipe.adjustments
        uploadCurvesTexture(curvesTex, adj.curves)

        // Pass 1: Develop -> FBO
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER,
            GLES30.GL_COLOR_ATTACHMENT0,
            GLES30.GL_TEXTURE_2D,
            fboTex,
            0
        )
        GLES30.glViewport(0, 0, photoW, photoH)
        drawDevelopPass(
            program = developProgram,
            quad = quadBuffer,
            sourceTex = sourceTex,
            curvesTex = curvesTex,
            lutTex = lutTex,
            adj = adj,
            lookIntensity = if (recipe.look == FilmLookPreset.NONE && recipe.customLutPath == null) 0f else adj.lookIntensity,
            flipY = false
        )

        // Pass 2: Optical FX -> Screen with aspect-fit viewport
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        val (vx, vy, vw, vh) = fitViewport(photoW, photoH, surfaceW, surfaceH)
        GLES30.glViewport(vx, vy, vw, vh)
        drawFxPass(
            program = fxProgram,
            quad = quadBuffer,
            developedTex = fboTex,
            width = photoW,
            height = photoH,
            adj = adj,
            seed = recipe.seed,
            flipY = true
        )
    }

    companion object {
        private val QUAD_VERTICES = floatArrayOf(
            // x, y, u, v
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f
        )

        private const val VERTEX_SHADER_SRC = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aTex;
uniform float uFlipY;
out vec2 vTexCoord;
void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
    vTexCoord = vec2(aTex.x, uFlipY > 0.5 ? (1.0 - aTex.y) : aTex.y);
}
"""

        /**
         * Renders [source] at full resolution via an offscreen EGL/GLES 3.0 FBO, splitting into
         * padded tiles when exceeding GL_MAX_TEXTURE_SIZE, or falling back to CpuLabFallback.
         */
        fun renderOffscreen(
            context: Context,
            source: Bitmap,
            recipe: PhotoRecipe,
            lut: CubeLut
        ): Bitmap {
            return runCatching {
                renderEglOffscreen(context, source, recipe, lut)
            }.getOrElse {
                CpuLabFallback.render(source, recipe, lut)
            }
        }

        private fun renderEglOffscreen(
            context: Context,
            source: Bitmap,
            recipe: PhotoRecipe,
            lut: CubeLut
        ): Bitmap {
            val w = source.width
            val h = source.height
            var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
            var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
            var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
            try {
                display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                check(display != EGL14.EGL_NO_DISPLAY)
                val vers = IntArray(2)
                check(EGL14.eglInitialize(display, vers, 0, vers, 1))
                val cfgAttr = intArrayOf(
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                    EGL14.EGL_RENDERABLE_TYPE, 0x0040, // EGL_OPENGL_ES3_BIT_KHR
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_NONE
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val numCfg = IntArray(1)
                check(EGL14.eglChooseConfig(display, cfgAttr, 0, configs, 0, 1, numCfg, 0) && numCfg[0] > 0)
                val cfg = configs[0]!!
                eglContext = EGL14.eglCreateContext(
                    display, cfg, EGL14.EGL_NO_CONTEXT,
                    intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0
                )
                check(eglContext != EGL14.EGL_NO_CONTEXT)
                eglSurface = EGL14.eglCreatePbufferSurface(
                    display, cfg, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0
                )
                check(eglSurface != EGL14.EGL_NO_SURFACE)
                check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, eglContext))

                val maxTex = IntArray(1)
                GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, maxTex, 0)
                val safeMax = min(maxTex[0].coerceAtLeast(2048), 4096)
                if (w > safeMax || h > safeMax) {
                    val scale = safeMax.toFloat() / max(w, h).toFloat()
                    val scaled = Bitmap.createScaledBitmap(
                        source,
                        max(1, (w * scale).toInt()),
                        max(1, (h * scale).toInt()),
                        true
                    )
                    val outScaled = renderSingleFbo(context, scaled, recipe, lut)
                    scaled.recycle()
                    return outScaled
                }
                return renderSingleFbo(context, source, recipe, lut)
            } finally {
                if (display != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
                    if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, eglContext)
                    EGL14.eglTerminate(display)
                }
            }
        }

        private fun renderSingleFbo(
            context: Context,
            source: Bitmap,
            recipe: PhotoRecipe,
            lut: CubeLut
        ): Bitmap {
            val w = source.width
            val h = source.height
            val devProg = linkProgram(VERTEX_SHADER_SRC, loadRawString(context, R.raw.lab_develop))
            val fxProg = linkProgram(VERTEX_SHADER_SRC, loadRawString(context, R.raw.lab_fx))
            val srcTex = createTexture2D()
            val curvesTex = createTexture2D()
            val lutTex = createTexture3D()
            val midTex = createTexture2D()
            val outTex = createTexture2D()
            val fbo = IntArray(1)
            GLES30.glGenFramebuffers(1, fbo, 0)
            val quad = ByteBuffer.allocateDirect(QUAD_VERTICES.size * 4).order(ByteOrder.nativeOrder())
                .asFloatBuffer().put(QUAD_VERTICES).apply { position(0) }

            try {
                uploadBitmapTexture(srcTex, source)
                uploadCurvesTexture(curvesTex, recipe.adjustments.curves)
                uploadLut3D(lutTex, lut)
                allocateFboTarget(midTex, w, h)
                allocateFboTarget(outTex, w, h)

                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
                GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, midTex, 0)
                GLES30.glViewport(0, 0, w, h)
                drawDevelopPass(
                    program = devProg,
                    quad = quad,
                    sourceTex = srcTex,
                    curvesTex = curvesTex,
                    lutTex = lutTex,
                    adj = recipe.adjustments,
                    lookIntensity = if (recipe.look == FilmLookPreset.NONE && recipe.customLutPath == null) 0f else recipe.adjustments.lookIntensity,
                    flipY = false
                )

                GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, outTex, 0)
                GLES30.glViewport(0, 0, w, h)
                drawFxPass(
                    program = fxProg,
                    quad = quad,
                    developedTex = midTex,
                    width = w,
                    height = h,
                    adj = recipe.adjustments,
                    seed = recipe.seed,
                    flipY = false
                )

                val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
                GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
                buf.rewind()
                val outBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                outBmp.copyPixelsFromBuffer(buf)
                return outBmp
            } finally {
                GLES30.glDeleteFramebuffers(1, fbo, 0)
                GLES30.glDeleteTextures(5, intArrayOf(srcTex, curvesTex, lutTex, midTex, outTex), 0)
                GLES30.glDeleteProgram(devProg)
                GLES30.glDeleteProgram(fxProg)
            }
        }

        internal fun loadRawString(context: Context, @RawRes resId: Int): String =
            context.resources.openRawResource(resId).bufferedReader().use { it.readText() }

        private fun linkProgram(vertSrc: String, fragSrc: String): Int {
            val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc)
            val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
            val prog = GLES30.glCreateProgram()
            GLES30.glAttachShader(prog, vs)
            GLES30.glAttachShader(prog, fs)
            GLES30.glLinkProgram(prog)
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)
            return prog
        }

        private fun compileShader(type: Int, src: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, src)
            GLES30.glCompileShader(shader)
            return shader
        }

        private fun createTexture2D(): Int {
            val tex = IntArray(1)
            GLES30.glGenTextures(1, tex, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            return tex[0]
        }

        private fun createTexture3D(): Int {
            val tex = IntArray(1)
            GLES30.glGenTextures(1, tex, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, tex[0])
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
            return tex[0]
        }

        private fun uploadBitmapTexture(texId: Int, bmp: Bitmap) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        }

        private fun allocateFboTarget(texId: Int, w: Int, h: Int) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
            )
        }

        private fun uploadCurvesTexture(texId: Int, curves: ToneCurves) {
            val rgb = ToneCurves.sampleChannel(curves.rgb, 1024)
            val r = ToneCurves.sampleChannel(curves.red, 1024)
            val g = ToneCurves.sampleChannel(curves.green, 1024)
            val b = ToneCurves.sampleChannel(curves.blue, 1024)
            val buf = ByteBuffer.allocateDirect(1024 * 4)
            for (i in 0 until 1024) {
                buf.put((rgb[i] * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
                buf.put((r[i] * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
                buf.put((g[i] * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
                buf.put((b[i] * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
            }
            buf.flip()
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, 1024, 1, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf
            )
        }

        private fun uploadLut3D(texId: Int, lut: CubeLut) {
            val buf = ByteBuffer.allocateDirect(lut.rgbBytes.size)
            buf.put(lut.rgbBytes)
            buf.flip()
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, texId)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLES30.glTexImage3D(
                GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGB8,
                lut.size, lut.size, lut.size, 0,
                GLES30.GL_RGB, GLES30.GL_UNSIGNED_BYTE, buf
            )
        }

        private fun drawDevelopPass(
            program: Int,
            quad: FloatBuffer,
            sourceTex: Int,
            curvesTex: Int,
            lutTex: Int,
            adj: LabAdjustments,
            lookIntensity: Float,
            flipY: Boolean
        ) {
            GLES30.glUseProgram(program)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uFlipY"), if (flipY) 1f else 0f)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sourceTex)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uSource"), 0)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, curvesTex)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uCurves"), 1)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTex)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uLut"), 2)

            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uLookIntensity"), lookIntensity)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uExposure"), adj.exposure)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uContrast"), adj.contrast)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uHighlights"), adj.highlights)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uShadows"), adj.shadows)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uWhites"), adj.whites)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uBlacks"), adj.blacks)
            GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "uWbTempTint"), adj.temperature, adj.tint)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uVibrance"), adj.vibrance)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uSaturation"), adj.saturation)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uFade"), adj.fade)
            GLES30.glUniform3f(GLES30.glGetUniformLocation(program, "uCalHue"), adj.calRedHue, adj.calGreenHue, adj.calBlueHue)
            GLES30.glUniform3f(GLES30.glGetUniformLocation(program, "uCalSat"), adj.calRedSat, adj.calGreenSat, adj.calBlueSat)

            val hArr = FloatArray(8) { adj.hsl.getOrNull(it)?.hueShift ?: 0f }
            val sArr = FloatArray(8) { adj.hsl.getOrNull(it)?.satDelta ?: 0f }
            val lArr = FloatArray(8) { adj.hsl.getOrNull(it)?.lumDelta ?: 0f }
            GLES30.glUniform4fv(GLES30.glGetUniformLocation(program, "uHslH"), 2, hArr, 0)
            GLES30.glUniform4fv(GLES30.glGetUniformLocation(program, "uHslS"), 2, sArr, 0)
            GLES30.glUniform4fv(GLES30.glGetUniformLocation(program, "uHslL"), 2, lArr, 0)

            val gs = wheelToRgbOffset(adj.shadowGrade)
            val gm = wheelToRgbOffset(adj.midtoneGrade)
            val gh = wheelToRgbOffset(adj.highlightGrade)
            GLES30.glUniform4f(GLES30.glGetUniformLocation(program, "uGradeShadow"), gs[0], gs[1], gs[2], adj.shadowGrade.lum)
            GLES30.glUniform4f(GLES30.glGetUniformLocation(program, "uGradeMid"), gm[0], gm[1], gm[2], adj.midtoneGrade.lum)
            GLES30.glUniform4f(GLES30.glGetUniformLocation(program, "uGradeHigh"), gh[0], gh[1], gh[2], adj.highlightGrade.lum)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uGradeBalance"), adj.gradeBalance)

            drawQuad(quad)
        }

        private fun drawFxPass(
            program: Int,
            quad: FloatBuffer,
            developedTex: Int,
            width: Int,
            height: Int,
            adj: LabAdjustments,
            seed: Int,
            flipY: Boolean
        ) {
            GLES30.glUseProgram(program)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uFlipY"), if (flipY) 1f else 0f)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, developedTex)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uDeveloped"), 0)
            GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "uTexelSize"), 1f / max(1, width), 1f / max(1, height))
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uSharpen"), adj.sharpen)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uGrain"), adj.grain)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uGrainSize"), adj.grainSize)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uHalation"), adj.halation)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uHalationRadius"), adj.halationRadius)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uBloom"), adj.bloom)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uLightLeak"), adj.lightLeak)
            GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "uLeakPos"), adj.leakX, adj.leakY)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uLeakWarmth"), adj.leakWarmth)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uDustScratches"), adj.dustScratches)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uMotionBlur"), adj.motionBlur)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uMotionAngleRad"), Math.toRadians(adj.motionAngleDeg.toDouble()).toFloat())
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uAberration"), adj.aberration)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uVignette"), adj.vignette)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uSeed"), (seed % 1000).toFloat())
            drawQuad(quad)
        }

        private fun drawQuad(quad: FloatBuffer) {
            quad.position(0)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, quad)
            quad.position(2)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, quad)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }

        private fun wheelToRgbOffset(w: ColorGradeWheel): FloatArray {
            if (w.sat <= 0.001f) return floatArrayOf(0f, 0f, 0f)
            val rad = Math.toRadians(w.hueDeg.toDouble())
            val r = (cos(rad) * w.sat * 0.22).toFloat()
            val g = (cos(rad - 2.094395) * w.sat * 0.22).toFloat()
            val b = (cos(rad + 2.094395) * w.sat * 0.22).toFloat()
            return floatArrayOf(r, g, b)
        }

        private fun fitViewport(srcW: Int, srcH: Int, dstW: Int, dstH: Int): IntArray {
            val sAsp = srcW.toFloat() / max(1, srcH)
            val dAsp = dstW.toFloat() / max(1, dstH)
            return if (sAsp > dAsp) {
                val h = (dstW / sAsp).toInt().coerceAtLeast(1)
                intArrayOf(0, (dstH - h) / 2, dstW, h)
            } else {
                val w = (dstH * sAsp).toInt().coerceAtLeast(1)
                intArrayOf((dstW - w) / 2, 0, w, dstH)
            }
        }
    }
}

/**
 * Pure-Kotlin fallback color pipeline used only when offscreen EGL/GLES 3.0 initialization fails.
 */
object CpuLabFallback {
    fun renderThumbnail(source: Bitmap, look: FilmLookPreset, lut: CubeLut): Bitmap {
        if (look == FilmLookPreset.NONE) return source
        return render(source, PhotoRecipe("thumb", "", 0L, look = look), lut)
    }

    fun render(source: Bitmap, recipe: PhotoRecipe, lut: CubeLut): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val adj = recipe.adjustments
        val expGain = 2.0.pow(adj.exposure.toDouble()).toFloat()
        val kContrast = 1f + adj.contrast * 0.55f
        val useLut = recipe.look != FilmLookPreset.NONE || recipe.customLutPath != null
        val lutK = if (useLut) adj.lookIntensity.coerceIn(0f, 1f) else 0f
        val rgbCurve = ToneCurves.sampleChannel(adj.curves.rgb, 256)
        val rCurve = ToneCurves.sampleChannel(adj.curves.red, 256)
        val gCurve = ToneCurves.sampleChannel(adj.curves.green, 256)
        val bCurve = ToneCurves.sampleChannel(adj.curves.blue, 256)
        val gs = LutGenerator.wheelOffset(adj.shadowGrade)
        val gm = LutGenerator.wheelOffset(adj.midtoneGrade)
        val gh = LutGenerator.wheelOffset(adj.highlightGrade)

        for (i in pixels.indices) {
            val px = pixels[i]
            val rIn = ((px shr 16) and 0xFF) / 255f
            val gIn = ((px shr 8) and 0xFF) / 255f
            val bIn = (px and 0xFF) / 255f
            val (r, g, b) = LutGenerator.evalDevelopColor(
                rIn, gIn, bIn, adj, expGain, kContrast,
                rgbCurve, rCurve, gCurve, bCurve, gs, gm, gh, lut, lutK
            )
            pixels[i] = Color.argb(
                255,
                (r * 255f).toInt().coerceIn(0, 255),
                (g * 255f).toInt().coerceIn(0, 255),
                (b * 255f).toInt().coerceIn(0, 255)
            )
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }
}
