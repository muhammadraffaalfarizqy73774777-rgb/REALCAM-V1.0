package com.raffa.realcam

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.Surface
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import java.util.concurrent.Executor
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * REALCAM V1.0
 *
 * CameraX -> Surface -> SurfaceTexture -> OpenGL ES 3.0 -> LutRenderer
 *
 * All OpenGL calls and SurfaceTexture.updateTexImage() are performed
 * on the GLSurfaceView GL thread.
 */
class LutCameraPreview @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs), Preview.SurfaceProvider {

    private val stateLock = Any()

    private val mainHandler = Handler(Looper.getMainLooper())

    private val mainExecutor = Executor { command ->
        if (Looper.myLooper() == Looper.getMainLooper()) {
            command.run()
        } else {
            mainHandler.post(command)
        }
    }

    private val lutRenderer = LutRenderer()

    @Volatile
    private var detached = false

    /**
     * The next request waiting for an available SurfaceTexture.
     */
    private var pendingRequest: SurfaceRequest? = null

    /**
     * The request currently using a Surface.
     *
     * Do not release its Surface or SurfaceTexture before CameraX
     * invokes the provideSurface result callback.
     */
    private var activeSession: SurfaceSession? = null

    /**
     * SurfaceTexture belonging to the current EGL context.
     */
    @Volatile
    private var currentSurfaceTexture: SurfaceTexture? = null

    @Volatile
    private var transformationInfo:
        SurfaceRequest.TransformationInfo? = null

    private val surfaceTextureMatrix = FloatArray(16)
    private val cameraTransformMatrix = FloatArray(16)
    private val combinedTextureMatrix = FloatArray(16)

    private var cameraTextureId = 0

    private data class SurfaceSession(
        val request: SurfaceRequest,
        val surface: Surface,
        val texture: SurfaceTexture
    )

    init {
        setEGLContextClientVersion(3)

        // Try to preserve the EGL context during normal pause/resume.
        // Android may still recreate it when necessary.
        setPreserveEGLContextOnPause(true)

        setRenderer(object : Renderer {

            override fun onSurfaceCreated(
                gl: GL10?,
                config: EGLConfig?
            ) {
                createCameraTexture()

                lutRenderer.onSurfaceCreated(
                    gl,
                    config
                )

                lutRenderer.setCameraTexture(
                    cameraTextureId
                )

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
                updateCameraFrame()

                lutRenderer.onDrawFrame(gl)
            }
        })

        renderMode = RENDERMODE_WHEN_DIRTY
    }

    /**
     * Creates an external OES texture and its SurfaceTexture.
     *
     * Called only from the GL thread.
     */
    private fun createCameraTexture() {
        val oldTexture = currentSurfaceTexture

        val oldTextureIsActive = synchronized(stateLock) {
            activeSession?.texture === oldTexture
        }

        if (oldTexture != null && !oldTextureIsActive) {
            oldTexture.setOnFrameAvailableListener(null)
            oldTexture.release()
        }

        val textureIds = IntArray(1)

        GLES30.glGenTextures(
            1,
            textureIds,
            0
        )

        val newTextureId = textureIds[0]

        if (newTextureId == 0) {
            throw IllegalStateException(
                "Unable to create camera OES texture."
            )
        }

        GLES30.glBindTexture(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            newTextureId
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

        val newSurfaceTexture = SurfaceTexture(
            newTextureId
        )

        newSurfaceTexture.setOnFrameAvailableListener(
            {
                if (!detached) {
                    requestRender()
                }
            },
            mainHandler
        )

        cameraTextureId = newTextureId
        currentSurfaceTexture = newSurfaceTexture

        resetCameraTransform()
    }

    /**
     * Updates the camera frame.
     *
     * updateTexImage() must remain on the GL thread.
     */
    private fun updateCameraFrame() {
        if (detached) return

        val texture = currentSurfaceTexture ?: return

        try {
            texture.updateTexImage()

            texture.getTransformMatrix(
                surfaceTextureMatrix
            )

            updateCombinedTextureTransform()

        } catch (_: RuntimeException) {
            // A frame can become unavailable during camera transitions.
            // Keep the rendering thread alive and wait for another frame.
        }
    }

    /**
     * Receives CameraX transformation information and combines the
     * available rotation/mirroring transform with SurfaceTexture's matrix.
     *
     * Full PreviewView-equivalent crop/aspect-ratio transformation is
     * not implemented here; see the integration notes below.
     */
    private fun updateCombinedTextureTransform() {
        val info = transformationInfo

        Matrix.setIdentityM(
            cameraTransformMatrix,
            0
        )

        if (info != null) {
            val rotation = if (info.hasCameraTransform()) {
                0f
            } else {
                -info.rotationDegrees.toFloat()
            }

            if (rotation != 0f) {
                Matrix.translateM(
                    cameraTransformMatrix,
                    0,
                    0.5f,
                    0.5f,
                    0f
                )

                Matrix.rotateM(
                    cameraTransformMatrix,
                    0,
                    rotation,
                    0f,
                    0f,
                    1f
                )

                Matrix.translateM(
                    cameraTransformMatrix,
                    0,
                    -0.5f,
                    -0.5f,
                    0f
                )
            }

            if (info.isMirroring) {
                val mirrorMatrix = FloatArray(16)

                Matrix.setIdentityM(
                    mirrorMatrix,
                    0
                )

                Matrix.translateM(
                    mirrorMatrix,
                    0,
                    0.5f,
                    0.5f,
                    0f
                )

                Matrix.scaleM(
                    mirrorMatrix,
                    0,
                    -1f,
                    1f,
                    1f
                )

                Matrix.translateM(
                    mirrorMatrix,
                    0,
                    -0.5f,
                    -0.5f,
                    0f
                )

                val result = FloatArray(16)

                Matrix.multiplyMM(
                    result,
                    0,
                    mirrorMatrix,
                    0,
                    cameraTransformMatrix,
                    0
                )

                System.arraycopy(
                    result,
                    0,
                    cameraTransformMatrix,
                    0,
                    16
                )
            }
        }

        Matrix.multiplyMM(
            combinedTextureMatrix,
            0,
            surfaceTextureMatrix,
            0,
            cameraTransformMatrix,
            0
        )

        lutRenderer.setTextureTransform(
            combinedTextureMatrix
        )
    }

    private fun resetCameraTransform() {
        Matrix.setIdentityM(
            surfaceTextureMatrix,
            0
        )

        Matrix.setIdentityM(
            cameraTransformMatrix,
            0
        )

        Matrix.setIdentityM(
            combinedTextureMatrix,
            0
        )

        lutRenderer.setTextureTransform(
            combinedTextureMatrix
        )
    }

    /**
     * CameraX requests a Surface for its Preview output.
     */
    override fun onSurfaceRequested(
        request: SurfaceRequest
    ) {
        if (detached) {
            request.willNotProvideSurface()
            return
        }

        val previousPendingRequest: SurfaceRequest?

        synchronized(stateLock) {
            if (detached) {
                request.willNotProvideSurface()
                return
            }

            previousPendingRequest = pendingRequest
            pendingRequest = request
        }

        previousPendingRequest?.willNotProvideSurface()

        request.setTransformationInfoListener(
            mainExecutor
        ) { info ->

            val isCurrentRequest = synchronized(stateLock) {
                pendingRequest === request ||
                    activeSession?.request === request
            }

            if (isCurrentRequest) {
                transformationInfo = info

                if (!detached) {
                    requestRender()
                }
            }
        }

        queueGlEvent {
            providePendingRequest()
        }
    }

    /**
     * Provides the pending CameraX request.
     *
     * Must be called on the GL thread because it accesses the
     * SurfaceTexture created for the current EGL context.
     */
    private fun providePendingRequest() {
        if (detached) return

        val texture = currentSurfaceTexture ?: return

        val session: SurfaceSession

        synchronized(stateLock) {
            if (detached) return

            // Never provide a second Surface while the previous one
            // is still owned by CameraX.
            if (activeSession != null) return

            val request = pendingRequest ?: return

            pendingRequest = null

            val resolution = request.resolution

            try {
                texture.setDefaultBufferSize(
                    resolution.width,
                    resolution.height
                )

                val surface = Surface(texture)

                session = SurfaceSession(
                    request = request,
                    surface = surface,
                    texture = texture
                )

                activeSession = session

            } catch (exception: RuntimeException) {
                request.willNotProvideSurface()
                return
            }
        }

        try {
            session.request.provideSurface(
                session.surface,
                mainExecutor
            ) {
                onSurfaceResult(session)
            }

        } catch (exception: RuntimeException) {
            onSurfaceResult(session)
        }
    }

    /**
     * CameraX has finished using the provided Surface.
     *
     * This is the only normal path that releases a provided Surface.
     */
    private fun onSurfaceResult(
        session: SurfaceSession
    ) {
        var releaseTexture = false
        var shouldContinue = false

        synchronized(stateLock) {
            if (activeSession === session) {
                activeSession = null
            }

            val isCurrentTexture =
                currentSurfaceTexture === session.texture

            if (!isCurrentTexture || detached) {
                if (isCurrentTexture) {
                    currentSurfaceTexture = null
                }

                releaseTexture = true
            }

            shouldContinue = !detached
        }

        // CameraX has now completed with this Surface.
        session.surface.release()

        if (releaseTexture) {
            session.texture.setOnFrameAvailableListener(null)
            session.texture.release()
        }

        if (shouldContinue) {
            queueGlEvent {
                providePendingRequest()
            }
        }
    }

    /**
     * Safely queues work for the GL thread.
     */
    private fun queueGlEvent(
        action: () -> Unit
    ) {
        if (detached) return

        try {
            queueEvent {
                if (!detached) {
                    action()
                }
            }
        } catch (_: IllegalStateException) {
            // The GL thread may be shutting down during detachment.
        }
    }

    /**
     * Changes the active LUT.
     */
    fun setLut(lut: CubeLut) {
        queueGlEvent {
            lutRenderer.setLut(lut)
            requestRender()
        }
    }

    /**
     * Sets LUT intensity from 0.0 to 1.0.
     */
    fun setLutIntensity(intensity: Float) {
        val safeIntensity = intensity.coerceIn(
            0f,
            1f
        )

        queueGlEvent {
            lutRenderer.setIntensity(
                safeIntensity
            )

            requestRender()
        }
    }

    /**
     * GLSurfaceView can be detached and attached again.
     */
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()

        detached = false
    }

    /**
     * Stop accepting new requests and reject any request that has
     * not yet received a Surface.
     *
     * An active Surface is deliberately NOT released here.
     * It remains owned by CameraX until its result callback arrives.
     */
    override fun onDetachedFromWindow() {
        val requestToReject: SurfaceRequest?
        val textureToRelease: SurfaceTexture?

        synchronized(stateLock) {
            detached = true

            requestToReject = pendingRequest
            pendingRequest = null

            val activeTexture = activeSession?.texture
            val currentTexture = currentSurfaceTexture

            textureToRelease = if (
                currentTexture != null &&
                currentTexture !== activeTexture
            ) {
                currentSurfaceTexture = null
                currentTexture
            } else {
                null
            }
        }

        requestToReject?.willNotProvideSurface()

        // Stop the GL thread before releasing an unused texture.
        super.onDetachedFromWindow()

        textureToRelease?.setOnFrameAvailableListener(null)
        textureToRelease?.release()
    }
}
