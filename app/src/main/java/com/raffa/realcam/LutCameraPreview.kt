
package com.raffa.realcam

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.Surface
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import java.util.concurrent.Executor
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class LutCameraPreview @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs), Preview.SurfaceProvider {

    private val mainHandler = Handler(Looper.getMainLooper())

    private val mainExecutor = Executor { command ->
        mainHandler.post(command)
    }

    private val lutRenderer = LutRenderer()

    @Volatile
    private var pendingRequest: SurfaceRequest? = null

    @Volatile
    private var surfaceTexture: SurfaceTexture? = null

    @Volatile
    private var cameraSurface: Surface? = null

    private val textureMatrix = FloatArray(16)

    init {
        setEGLContextClientVersion(3)

        setRenderer(object : Renderer {

            override fun onSurfaceCreated(
                gl: GL10?,
                config: EGLConfig?
            ) {
                lutRenderer.onSurfaceCreated(gl, config)

                val textures = IntArray(1)

                GLES30.glGenTextures(
                    1,
                    textures,
                    0
                )

                val textureId = textures[0]

                GLES30.glBindTexture(
                    GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    textureId
                )

                GLES30.glTexParameteri(
                    GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES30.GL_TEXTURE_MIN_FILTER,
                    GLES30.GL_LINEAR
                )

                GLES30.glTexParameteri(
                    GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES30.GL_TEXTURE_MAG_FILTER,
                    GLES30.GL_LINEAR
                )

                GLES30.glTexParameteri(
                    GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES30.GL_TEXTURE_WRAP_S,
                    GLES30.GL_CLAMP_TO_EDGE
                )

                GLES30.glTexParameteri(
                    GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES30.GL_TEXTURE_WRAP_T,
                    GLES30.GL_CLAMP_TO_EDGE
                )

                val texture = SurfaceTexture(textureId)

                texture.setOnFrameAvailableListener {
                    requestRender()
                }

                surfaceTexture = texture

                // Nama fungsi disesuaikan dengan LutRenderer.kt.
                lutRenderer.setCameraTexture(textureId)

                providePendingRequest()
            }

            override fun onSurfaceChanged(
                gl: GL10?,
                width: Int,
                height: Int
            ) {
                lutRenderer.onSurfaceChanged(
                    gl,
                    width,
                    height
                )
            }

            override fun onDrawFrame(gl: GL10?) {

                val texture = surfaceTexture

                if (texture != null) {
                    try {
                        texture.updateTexImage()

                        texture.getTransformMatrix(
                            textureMatrix
                        )

                        lutRenderer.setTextureTransform(
                            textureMatrix
                        )

                    } catch (_: RuntimeException) {
                        // Abaikan frame yang gagal diperbarui.
                    }
                }

                lutRenderer.onDrawFrame(gl)
            }
        })

        renderMode = RENDERMODE_WHEN_DIRTY
    }

    override fun onSurfaceRequested(
        request: SurfaceRequest
    ) {
        pendingRequest = request

        queueEvent {
            providePendingRequest()
        }
    }

    private fun providePendingRequest() {

        val texture = surfaceTexture ?: return
        val request = pendingRequest ?: return

        if (cameraSurface != null) return

        pendingRequest = null

        val surface = Surface(texture)

        cameraSurface = surface

        request.provideSurface(
            surface,
            mainExecutor
        ) {

            if (cameraSurface === surface) {
                cameraSurface = null
            }

            surface.release()
        }
    }

    fun setLut(lut: CubeLut) {
        queueEvent {
            lutRenderer.setLut(lut)
            requestRender()
        }
    }

    fun setLutIntensity(intensity: Float) {
        queueEvent {
            lutRenderer.setIntensity(
                intensity.coerceIn(0f, 1f)
            )

            requestRender()
        }
    }

    override fun onDetachedFromWindow() {

        val texture = surfaceTexture
        val surface = cameraSurface

        surfaceTexture = null
        cameraSurface = null
        pendingRequest = null

        if (texture != null || surface != null) {
            queueEvent {
                surface?.release()
                texture?.release()
            }
        }

        super.onDetachedFromWindow()
    }
}
