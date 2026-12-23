package com.raffa.realcam

import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * OpenGL ES 3.0 LUT rendering core.
 *
 * The caller supplies an external OES camera texture ID. This class renders that
 * texture through a 3D LUT texture. CameraX SurfaceProcessor / SurfaceTexture
 * wiring is intentionally kept outside this class and must be added before
 * enabling it in MainActivity.
 *
 * Call setLut() and setIntensity() on the GL thread (for GLSurfaceView use
 * queueEvent { renderer.setLut(...) }).
 */
class LutRenderer(
    @Volatile private var cameraTextureId: Int = 0
) : GLSurfaceView.Renderer {

    @Volatile private var pendingLut: CubeLut = CubeLut.identity()
    @Volatile private var pendingIntensity: Float = 1f

    private var program = 0
    private var lutTextureId = 0
    private var positionHandle = 0
    private var texCoordHandle = 0
    private var cameraSamplerHandle = 0
    private var lutSamplerHandle = 0
    private var intensityHandle = 0
    private var domainMinHandle = 0
    private var domainMaxHandle = 0
    private var vertexBuffer: FloatBuffer
    private var texBuffer: FloatBuffer
    private var uploadedLut: CubeLut? = null

    init {
        val vertices = floatArrayOf(
            -1f, -1f, 1f, -1f, -1f, 1f,
            -1f, 1f, 1f, -1f, 1f, 1f
        )
        val tex = floatArrayOf(
            0f, 1f, 1f, 1f, 0f, 0f,
            0f, 0f, 1f, 1f, 1f, 0f
        )
        vertexBuffer = ByteBuffer.allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(vertices); position(0) }
        texBuffer = ByteBuffer.allocateDirect(tex.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(tex); position(0) }
    }

    fun setCameraTexture(textureId: Int) {
        cameraTextureId = textureId
    }

    fun setLut(lut: CubeLut) {
        pendingLut = lut
    }

    fun setIntensity(value: Float) {
        pendingIntensity = value.coerceIn(0f, 1f)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        positionHandle = GLES30.glGetAttribLocation(program, "aPosition")
        texCoordHandle = GLES30.glGetAttribLocation(program, "aTexCoord")
        cameraSamplerHandle = GLES30.glGetUniformLocation(program, "uCamera")
        lutSamplerHandle = GLES30.glGetUniformLocation(program, "uLut")
        intensityHandle = GLES30.glGetUniformLocation(program, "uIntensity")
        domainMinHandle = GLES30.glGetUniformLocation(program, "uDomainMin")
        domainMaxHandle = GLES30.glGetUniformLocation(program, "uDomainMax")
        createLutTexture()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        if (program == 0 || cameraTextureId == 0) return

        if (uploadedLut !== pendingLut) uploadLut(pendingLut)

        GLES30.glUseProgram(program)

        vertexBuffer.position(0)
        GLES30.glEnableVertexAttribArray(positionHandle)
        GLES30.glVertexAttribPointer(positionHandle, 2, GLES30.GL_FLOAT, false, 0, vertexBuffer)

        texBuffer.position(0)
        GLES30.glEnableVertexAttribArray(texCoordHandle)
        GLES30.glVertexAttribPointer(texCoordHandle, 2, GLES30.GL_FLOAT, false, 0, texBuffer)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
        GLES30.glUniform1i(cameraSamplerHandle, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTextureId)
        GLES30.glUniform1i(lutSamplerHandle, 1)

        GLES30.glUniform1f(intensityHandle, pendingIntensity)
        val lut = pendingLut
        GLES30.glUniform3f(domainMinHandle, lut.domainMin[0], lut.domainMin[1], lut.domainMin[2])
        GLES30.glUniform3f(domainMaxHandle, lut.domainMax[0], lut.domainMax[1], lut.domainMax[2])

        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        GLES30.glDisableVertexAttribArray(positionHandle)
        GLES30.glDisableVertexAttribArray(texCoordHandle)
    }

    private fun createLutTexture() {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        lutTextureId = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTextureId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
        uploadLut(pendingLut)
    }

    private fun uploadLut(lut: CubeLut) {
        if (lutTextureId == 0) return
        val bytes = ByteBuffer.allocateDirect(lut.rgb.size)
            .order(ByteOrder.nativeOrder())
        lut.rgb.forEach { value ->
            bytes.put((value.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte())
        }
        bytes.position(0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTextureId)
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGB8,
            lut.size, lut.size, lut.size, 0,
            GLES30.GL_RGB, GLES30.GL_UNSIGNED_BYTE, bytes
        )
        uploadedLut = lut
    }

    private fun createProgram(vertex: String, fragment: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertex)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragment)
        val result = GLES30.glCreateProgram()
        GLES30.glAttachShader(result, vs)
        GLES30.glAttachShader(result, fs)
        GLES30.glLinkProgram(result)
        val status = IntArray(1)
        GLES30.glGetProgramiv(result, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(result)
            GLES30.glDeleteProgram(result)
            throw IllegalStateException("LUT shader link failed: $log")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return result
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw IllegalStateException("LUT shader compile failed: $log")
        }
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            #version 300 es
            in vec2 aPosition;
            in vec2 aTexCoord;
            out vec2 vTexCoord;
            void main() {
                gl_Position = vec4(aPosition, 0.0, 1.0);
                vTexCoord = aTexCoord;
            }
        """

        private const val FRAGMENT_SHADER = """
            #version 300 es
            #extension GL_OES_EGL_image_external_essl3 : require
            precision highp float;
            in vec2 vTexCoord;
            layout(location = 0) out vec4 outColor;
            uniform samplerExternalOES uCamera;
            uniform sampler3D uLut;
            uniform float uIntensity;
            uniform vec3 uDomainMin;
            uniform vec3 uDomainMax;

            void main() {
                vec4 camera = texture(uCamera, vTexCoord);
                vec3 normalizedColor = clamp(
                    (camera.rgb - uDomainMin) / (uDomainMax - uDomainMin),
                    0.0, 1.0
                );
                float edge = 1.0 / 64.0;
                vec3 lutCoord = normalizedColor * (1.0 - edge) + edge * 0.5;
                vec3 graded = texture(uLut, lutCoord).rgb;
                outColor = vec4(mix(camera.rgb, graded, uIntensity), camera.a);
            }
        """
    }
}
