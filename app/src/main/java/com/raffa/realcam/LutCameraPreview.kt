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
import androidx.core.content.ContextCompat
import java.util.concurrent.Executor
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * CameraX to OpenGL bridge for REALCAM live LUT preview.
 *
 * CameraX sends its preview frames into a SurfaceTexture.
 * OpenGL receives the external texture and applies LutRenderer.
 */
class LutCameraPreview @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs), Preview.SurfaceProvider {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor: Executor =
        ContextCompat.getMainExecutor(context)

    private val lutRenderer = LutRenderer()

    @Volatile
    private var surfaceTexture: SurfaceTexture? = null

    @Volatile
    private var pendingRequest: SurfaceRequest? = null

    @Volatile
    private var cameraSurface: Surface? = null

    init {
        setEGLContextClientVersion(3)
        setPreserveEGLContextOnPause(true)

        setRenderer(object : GLSurfaceView.Renderer {

            override fun onSurfaceCreated(
                gl: GL10?,
                config: EGLConfig?
            ) {
                val textureIds = IntArray(1)

                GLES30.glGenTextures(1, textureIds, 0)

                val textureId = textureIds[0]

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

                texture.setOnFrameAvailableListener({
                    requestRender()
                }, mainHandler)

                surfaceTexture = texture

                lutRenderer.setCameraTexture(textureId)
                lutRenderer.onSurfaceCreated(gl, config)

                mainHandler.post {
                    providePendingRequest()
                }
            }

            override fun onSurfaceChanged(
                gl: GL10?,
                width: Int,
                height: Int
            ) {
                lutRenderer.onSurfaceChanged(gl, width, height)
            }

            override fun onDrawFrame(gl: GL10?) {
                try {
                    surfaceTexture?.updateTexImage()
                } catch (_: Exception) {
                    // A frame may become unavailable during camera shutdown.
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
        val request = pendingRequest ?: return
        val texture = surfaceTexture ?: return

        pendingRequest = null

        try {
            val resolution = request.resolution

            texture.setDefaultBufferSize(
                resolution.width,
                resolution.height
            )

            val surface = Surface(texture)
            cameraSurface = surface

            request.provideSurface(
                surface,
                mainExecutor
            ) {
                surface.release()

                if (cameraSurface === surface) {
                    cameraSurface = null
                }
            }

        } catch (exception: Exception) {
            pendingRequest = null
            post {
                // CameraX will report the surface failure.
            }
        }
    }

    fun setLut(lut: CubeLut) {
        queueEvent {
            lutRenderer.setLut(lut)
            requestRender()
        }
    }

    fun setIntensity(value: Float) {
        queueEvent {
            lutRenderer.setIntensity(value)
            requestRender()
        }
    }

    fun clearLut() {
        setLut(CubeLut.identity())
    }

    override fun onDetachedFromWindow() {
        pendingRequest = null

        queueEvent {
            surfaceTexture?.setOnFrameAvailableListener(null)
            surfaceTexture?.release()
            surfaceTexture = null

            cameraSurface?.release()
            cameraSurface = null
        }

        super.onDetachedFromWindow()
    }
}
