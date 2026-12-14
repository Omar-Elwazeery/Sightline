package com.sightline.app.camera

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.view.Surface
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.core.content.ContextCompat
import com.sightline.app.lab.CubeLut
import com.sightline.app.lab.FilmLookPreset
import com.sightline.app.lab.LutGenerator
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.hypot
import kotlin.math.max

/**
 * Live 30+ FPS OpenGL ES 3.0 CameraX Preview surface rendering external camera frames
 * through the Phase 2 3D film LUT with exact aspect-ratio-preserving center-crop scaling.
 */
class GlCameraPreviewView(
    context: Context
) : GLSurfaceView(context), Preview.SurfaceProvider {

    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val frameAvailable = AtomicBoolean(false)

    @Volatile
    private var activeLook: FilmLookPreset = FilmLookPreset.NONE
    @Volatile
    private var activeLut: CubeLut = LutGenerator.generateIdentity()
    @Volatile
    private var lutDirty = true
    @Volatile
    private var bufferW = 0
    @Volatile
    private var bufferH = 0

    private var surfaceTexture: SurfaceTexture? = null
    private var cameraSurface: Surface? = null
    private var pendingRequest: SurfaceRequest? = null
    private val texMatrix = FloatArray(16).apply {
        android.opengl.Matrix.setIdentityM(this, 0)
    }

    private var oesTex = 0
    private var lutTex = 0
    private var program = 0
    private var viewW = 1
    private var viewH = 1

    private val quadBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(QUAD)
        .apply { position(0) }

    private val renderer = object : Renderer {
        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES30.glClearColor(0.035f, 0.035f, 0.031f, 1f)
            oesTex = createOesTexture()
            lutTex = createLut3DTexture()
            program = buildProgram(VERT_SRC, FRAG_SRC)
            val st = SurfaceTexture(oesTex).apply {
                setOnFrameAvailableListener {
                    frameAvailable.set(true)
                    requestRender()
                }
            }
            surfaceTexture = st
            cameraSurface = Surface(st)

            val pending = pendingRequest
            pendingRequest = null
            if (pending != null) {
                provideToRequest(pending, st)
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            viewW = max(1, width)
            viewH = max(1, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            val st = surfaceTexture ?: return
            if (frameAvailable.compareAndSet(true, false)) {
                st.updateTexImage()
                st.getTransformMatrix(texMatrix)
            }
            if (lutDirty) {
                uploadLut(lutTex, activeLut)
                lutDirty = false
            }

            GLES30.glViewport(0, 0, viewW, viewH)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glUseProgram(program)

            val (cropX, cropY) = computeCenterCropScale(bufferW, bufferH, viewW, viewH, texMatrix)
            GLES30.glUniform2f(
                GLES30.glGetUniformLocation(program, "uCropScale"),
                cropX,
                cropY
            )
            GLES30.glUniformMatrix4fv(
                GLES30.glGetUniformLocation(program, "uTexMatrix"),
                1, false, texMatrix, 0
            )
            GLES30.glUniform1f(
                GLES30.glGetUniformLocation(program, "uLutMix"),
                if (activeLook == FilmLookPreset.NONE) 0f else 1f
            )

            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uCamera"), 0)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTex)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uLut"), 1)

            quadBuffer.position(0)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, quadBuffer)
            quadBuffer.position(2)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, quadBuffer)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }
    }

    init {
        setEGLContextClientVersion(3)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun setLook(preset: FilmLookPreset, lut: CubeLut) {
        activeLook = preset
        activeLut = lut
        lutDirty = true
        requestRender()
    }

    private fun provideToRequest(request: SurfaceRequest, st: SurfaceTexture) {
        val res = request.resolution
        bufferW = res.width
        bufferH = res.height
        st.setDefaultBufferSize(res.width, res.height)
        val surf = cameraSurface ?: Surface(st).also { cameraSurface = it }
        request.provideSurface(surf, mainExecutor) {
            // Surface released when CameraX unbinds
        }
    }

    override fun onSurfaceRequested(request: SurfaceRequest) {
        queueEvent {
            bufferW = request.resolution.width
            bufferH = request.resolution.height
            val st = surfaceTexture
            if (st == null) {
                pendingRequest?.willNotProvideSurface()
                pendingRequest = request
            } else {
                provideToRequest(request, st)
            }
        }
    }

    override fun onDetachedFromWindow() {
        pendingRequest?.willNotProvideSurface()
        pendingRequest = null
        cameraSurface?.release()
        cameraSurface = null
        surfaceTexture?.release()
        surfaceTexture = null
        super.onDetachedFromWindow()
    }

    companion object {
        private val QUAD = floatArrayOf(
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f
        )

        private const val VERT_SRC = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aTex;
uniform mat4 uTexMatrix;
uniform vec2 uCropScale;
out vec2 vUv;
out vec2 vScreenUv;
void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
    vScreenUv = aTex;
    vec2 cropped = (aTex - vec2(0.5)) * uCropScale + vec2(0.5);
    vUv = (uTexMatrix * vec4(cropped, 0.0, 1.0)).xy;
}
"""

        private const val FRAG_SRC = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;

in vec2 vUv;
in vec2 vScreenUv;
out vec4 fragColor;

uniform samplerExternalOES uCamera;
uniform highp sampler3D uLut;
uniform float uLutMix;

void main() {
    vec3 rgb = clamp(texture(uCamera, vUv).rgb, 0.0, 1.0);
    if (uLutMix > 0.001) {
        vec3 lutRgb = texture(uLut, rgb * (32.0 / 33.0) + (0.5 / 33.0)).rgb;
        rgb = mix(rgb, lutRgb, uLutMix);
    }
    fragColor = vec4(rgb, 1.0);
}
"""

        internal fun computeCenterCropScale(
            bufW: Int,
            bufH: Int,
            viewW: Int,
            viewH: Int,
            texMatrix: FloatArray
        ): Pair<Float, Float> {
            if (bufW <= 0 || bufH <= 0 || viewW <= 0 || viewH <= 0 || texMatrix.size < 6) {
                return 1f to 1f
            }
            val effW = hypot((texMatrix[0] * bufW).toDouble(), (texMatrix[1] * bufH).toDouble()).toFloat()
            val effH = hypot((texMatrix[4] * bufW).toDouble(), (texMatrix[5] * bufH).toDouble()).toFloat()
            if (effW <= 1e-3f || effH <= 1e-3f) return 1f to 1f

            val texAspect = effW / effH
            val viewAspect = viewW.toFloat() / viewH.toFloat()
            return if (texAspect > viewAspect) {
                (viewAspect / texAspect).coerceIn(0.1f, 1f) to 1f
            } else {
                1f to (texAspect / viewAspect).coerceIn(0.1f, 1f)
            }
        }

        private fun createOesTexture(): Int {
            val t = IntArray(1)
            GLES30.glGenTextures(1, t, 0)
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, t[0])
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            return t[0]
        }

        private fun createLut3DTexture(): Int {
            val t = IntArray(1)
            GLES30.glGenTextures(1, t, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, t[0])
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
            return t[0]
        }

        private fun uploadLut(texId: Int, lut: CubeLut) {
            val buf = ByteBuffer.allocateDirect(lut.rgbBytes.size).put(lut.rgbBytes).apply { flip() }
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, texId)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLES30.glTexImage3D(
                GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGB8,
                lut.size, lut.size, lut.size, 0,
                GLES30.GL_RGB, GLES30.GL_UNSIGNED_BYTE, buf
            )
        }

        private fun buildProgram(vert: String, frag: String): Int {
            val vs = GLES30.glCreateShader(GLES30.GL_VERTEX_SHADER).also {
                GLES30.glShaderSource(it, vert); GLES30.glCompileShader(it)
            }
            val fs = GLES30.glCreateShader(GLES30.GL_FRAGMENT_SHADER).also {
                GLES30.glShaderSource(it, frag); GLES30.glCompileShader(it)
            }
            return GLES30.glCreateProgram().also {
                GLES30.glAttachShader(it, vs)
                GLES30.glAttachShader(it, fs)
                GLES30.glLinkProgram(it)
                GLES30.glDeleteShader(vs)
                GLES30.glDeleteShader(fs)
            }
        }
    }
}
