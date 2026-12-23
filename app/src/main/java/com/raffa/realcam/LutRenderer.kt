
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
 * REALCAM OpenGL ES 3.0 LUT Renderer.
 *
 * Renders a CameraX external OES texture through a 3D .cube LUT.
 * All OpenGL operations run on the GLSurfaceView GL thread.
 */
class LutRenderer(
    @Volatile private var cameraTextureId: Int = 0
) : GLSurfaceView.Renderer {

    @Volatile
    private var pendingLut: CubeLut = CubeLut.identity()

    @Volatile
    private var pendingIntensity: Float = 1f

    @Volatile
    private var pendingTextureTransform: FloatArray =
        IDENTITY_MATRIX.copyOf()

    private var program = 0
    private var lutTextureId = 0

    private var positionHandle = -1
    private var texCoordHandle = -1
    private var cameraSamplerHandle = -1
    private var lutSamplerHandle = -1
    private var intensityHandle = -1
    private var domainMinHandle = -1
    private var domainMaxHandle = -1
    private var lutSizeHandle = -1
    private var textureTransformHandle = -1

    private lateinit var vertexBuffer: FloatBuffer
    private lateinit var texBuffer: FloatBuffer

    private var uploadedLut: CubeLut? = null

    init {
        val vertices = floatArrayOf(
            -1f, -1f,
             1f, -1f,
            -1f,  1f,
            -1f,  1f,
             1f, -1f,
             1f,  1f
        )

        val texCoords = floatArrayOf(
            0f, 1f,
            1f, 1f,
            0f, 0f,
            0f, 0f,
            1f, 1f,
            1f, 0f
        )

        vertexBuffer = ByteBuffer.allocateDirect(
            vertices.size * 4
        ).order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(vertices)
                position(0)
            }

        texBuffer = ByteBuffer.allocateDirect(
            texCoords.size * 4
        ).order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(texCoords)
                position(0)
            }
    }

    fun setCameraTexture(textureId: Int) {
        cameraTextureId = textureId
    }

    fun setLut(lut: CubeLut) {
        pendingLut = lut
    }

    /**
     * Intensity range: 0.0 to 1.0.
     */
    fun setIntensity(value: Float) {
        pendingIntensity = value.coerceIn(0f, 1f)
    }

    /**
     * Receives SurfaceTexture.getTransformMatrix() output.
     * Must be called with a 16-element matrix.
     */
    fun setTextureTransform(matrix: FloatArray) {
        require(matrix.size == 16) {
            "Texture transform must contain 16 values."
        }

        pendingTextureTransform = matrix.copyOf()
    }

    override fun onSurfaceCreated(
        gl: GL10?,
        config: EGLConfig?
    ) {
        GLES30.glClearColor(0f, 0f, 0f, 1f)

        program = createProgram(
            VERTEX_SHADER,
            FRAGMENT_SHADER
        )

        positionHandle =
            GLES30.glGetAttribLocation(program, "aPosition")

        texCoordHandle =
            GLES30.glGetAttribLocation(program, "aTexCoord")

        cameraSamplerHandle =
            GLES30.glGetUniformLocation(program, "uCamera")

        lutSamplerHandle =
            GLES30.glGetUniformLocation(program, "uLut")

        intensityHandle =
            GLES30.glGetUniformLocation(program, "uIntensity")

        domainMinHandle =
            GLES30.glGetUniformLocation(program, "uDomainMin")

        domainMaxHandle =
            GLES30.glGetUniformLocation(program, "uDomainMax")

        lutSizeHandle =
            GLES30.glGetUniformLocation(program, "uLutSize")

        textureTransformHandle =
            GLES30.glGetUniformLocation(
                program,
                "uTextureTransform"
            )

        createLutTexture()
    }

    override fun onSurfaceChanged(
        gl: GL10?,
        width: Int,
        height: Int
    ) {
        GLES30.glViewport(
            0,
            0,
            width,
            height
        )
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        if (program == 0 || cameraTextureId == 0) {
            return
        }

        val lut = pendingLut

        if (uploadedLut !== lut) {
            uploadLut(lut)
        }

        GLES30.glUseProgram(program)

        vertexBuffer.position(0)

        GLES30.glEnableVertexAttribArray(
            positionHandle
        )

        GLES30.glVertexAttribPointer(
            positionHandle,
            2,
            GLES30.GL_FLOAT,
            false,
            0,
            vertexBuffer
        )

        texBuffer.position(0)

        GLES30.glEnableVertexAttribArray(
            texCoordHandle
        )

        GLES30.glVertexAttribPointer(
            texCoordHandle,
            2,
            GLES30.GL_FLOAT,
            false,
            0,
            texBuffer
        )

        // Camera texture
        GLES30.glActiveTexture(
            GLES30.GL_TEXTURE0
        )

        GLES30.glBindTexture(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            cameraTextureId
        )

        GLES30.glUniform1i(
            cameraSamplerHandle,
            0
        )

        // 3D LUT texture
        GLES30.glActiveTexture(
            GLES30.GL_TEXTURE1
        )

        GLES30.glBindTexture(
            GLES30.GL_TEXTURE_3D,
            lutTextureId
        )

        GLES30.glUniform1i(
            lutSamplerHandle,
            1
        )

        // LUT intensity
        GLES30.glUniform1f(
            intensityHandle,
            pendingIntensity
        )

        // LUT domain
        GLES30.glUniform3f(
            domainMinHandle,
            lut.domainMin[0],
            lut.domainMin[1],
            lut.domainMin[2]
        )

        GLES30.glUniform3f(
            domainMaxHandle,
            lut.domainMax[0],
            lut.domainMax[1],
            lut.domainMax[2]
        )

        // Actual LUT dimension
        GLES30.glUniform1f(
            lutSizeHandle,
            lut.size.toFloat()
        )

        // Camera texture transformation
        GLES30.glUniformMatrix4fv(
            textureTransformHandle,
            1,
            false,
            pendingTextureTransform,
            0
        )

        GLES30.glDrawArrays(
            GLES30.GL_TRIANGLES,
            0,
            6
        )

        GLES30.glDisableVertexAttribArray(
            positionHandle
        )

        GLES30.glDisableVertexAttribArray(
            texCoordHandle
        )
    }

    private fun createLutTexture() {
        val ids = IntArray(1)

        GLES30.glGenTextures(
            1,
            ids,
            0
        )

        lutTextureId = ids[0]

        GLES30.glBindTexture(
            GLES30.GL_TEXTURE_3D,
            lutTextureId
        )

        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_3D,
            GLES30.GL_TEXTURE_MIN_FILTER,
            GLES30.GL_LINEAR
        )

        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_3D,
            GLES30.GL_TEXTURE_MAG_FILTER,
            GLES30.GL_LINEAR
        )

        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_3D,
            GLES30.GL_TEXTURE_WRAP_S,
            GLES30.GL_CLAMP_TO_EDGE
        )

        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_3D,
            GLES30.GL_TEXTURE_WRAP_T,
            GLES30.GL_CLAMP_TO_EDGE
        )

        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_3D,
            GLES30.GL_TEXTURE_WRAP_R,
            GLES30.GL_CLAMP_TO_EDGE
        )

        uploadLut(pendingLut)
    }

    private fun uploadLut(lut: CubeLut) {
        if (lutTextureId == 0) return

        require(lut.size in 2..64)
        require(
            lut.rgb.size == lut.size * lut.size * lut.size * 3
        )

        val bytes = ByteBuffer.allocateDirect(
            lut.rgb.size
        ).order(ByteOrder.nativeOrder())

        lut.rgb.forEach { value ->
            val safeValue = value.coerceIn(0f, 1f)

            bytes.put(
                (safeValue * 255f + 0.5f).toInt().toByte()
            )
        }

        bytes.position(0)

        GLES30.glBindTexture(
            GLES30.GL_TEXTURE_3D,
            lutTextureId
        )

        GLES30.glPixelStorei(
            GLES30.GL_UNPACK_ALIGNMENT,
            1
        )

        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D,
            0,
            GLES30.GL_RGB8,
            lut.size,
            lut.size,
            lut.size,
            0,
            GLES30.GL_RGB,
            GLES30.GL_UNSIGNED_BYTE,
            bytes
        )

        uploadedLut = lut
    }

    private fun createProgram(
        vertex: String,
        fragment: String
    ): Int {
        val vs = compileShader(
            GLES30.GL_VERTEX_SHADER,
            vertex
        )

        val fs = compileShader(
            GLES30.GL_FRAGMENT_SHADER,
            fragment
        )

        val result = GLES30.glCreateProgram()

        GLES30.glAttachShader(result, vs)
        GLES30.glAttachShader(result, fs)

        GLES30.glLinkProgram(result)

        val status = IntArray(1)

        GLES30.glGetProgramiv(
            result,
            GLES30.GL_LINK_STATUS,
            status,
            0
        )

        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(result)

            GLES30.glDeleteProgram(result)
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)

            throw IllegalStateException(
                "LUT shader link failed: $log"
            )
        }

        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)

        return result
    }

    private fun compileShader(
        type: Int,
        source: String
    ): Int {
        val shader = GLES30.glCreateShader(type)

        GLES30.glShaderSource(
            shader,
            source
        )

        GLES30.glCompileShader(shader)

        val status = IntArray(1)

        GLES30.glGetShaderiv(
            shader,
            GLES30.GL_COMPILE_STATUS,
            status,
            0
        )

        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)

            GLES30.glDeleteShader(shader)

            throw IllegalStateException(
                "LUT shader compilation failed: $log"
            )
        }

        return shader
    }

    companion object {

        private val IDENTITY_MATRIX = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )

        private const val VERTEX_SHADER = """
            #version 300 es

            in vec2 aPosition;
            in vec2 aTexCoord;

            out vec2 vTexCoord;

            uniform mat4 uTextureTransform;

            void main() {
                gl_Position = vec4(
                    aPosition,
                    0.0,
                    1.0
                );

                vec4 transformed = uTextureTransform *
                    vec4(aTexCoord, 0.0, 1.0);

                vTexCoord = transformed.xy;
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
            uniform float uLutSize;

            uniform vec3 uDomainMin;
            uniform vec3 uDomainMax;

            void main() {

                vec4 camera = texture(
                    uCamera,
                    vTexCoord
                );

                vec3 domainRange = max(
                    uDomainMax - uDomainMin,
                    vec3(0.000001)
                );

                vec3 normalizedColor = clamp(
                    (camera.rgb - uDomainMin) / domainRange,
                    0.0,
                    1.0
                );

                // Sample from the center of LUT texels.
                float edge = 1.0 / uLutSize;

                vec3 lutCoord =
                    normalizedColor * (1.0 - edge)
                    + vec3(edge * 0.5);

                vec3 graded = texture(
                    uLut,
                    lutCoord
                ).rgb;

                vec3 finalColor = mix(
                    camera.rgb,
                    graded,
                    uIntensity
                );

                outColor = vec4(
                    finalColor,
                    camera.a
                );
            }
        """
    }
}
