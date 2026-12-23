
package com.raffa.realcam

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.io.File

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            RealCamApp()
        }
    }
}

@Composable
fun RealCamApp() {
    val context = LocalContext.current

    var permissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = granted
    }

    LaunchedEffect(Unit) {
        if (!permissionGranted) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var facing by remember {
        mutableIntStateOf(CameraSelector.LENS_FACING_BACK)
    }

    var flashEnabled by remember {
        mutableStateOf(false)
    }

    var imageCapture by remember {
        mutableStateOf<ImageCapture?>(null)
    }

    var status by remember {
        mutableStateOf("REALCAM V1.0")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "REALCAM",
                color = Color.White,
                style = MaterialTheme.typography.titleLarge
            )

            Text(
                status,
                color = Color.Gray,
                style = MaterialTheme.typography.labelSmall
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (permissionGranted) {
                CameraPreview(
                    facing = facing,
                    flashEnabled = flashEnabled,
                    onCaptureReady = {
                        imageCapture = it
                    },
                    onCameraError = {
                        status = it
                    }
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Izin kamera diperlukan",
                        color = Color.White
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF101010))
                .padding(20.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {

            TextButton(
                onClick = {
                    flashEnabled = !flashEnabled
                }
            ) {
                Text(
                    if (flashEnabled) "FLASH ON" else "FLASH OFF",
                    color = Color.White
                )
            }

            Button(
                onClick = {
                    val capture = imageCapture

                    if (capture != null) {
                        val folder = File(
                            Environment.getExternalStoragePublicDirectory(
                                Environment.DIRECTORY_PICTURES
                            ),
                            "REALCAM"
                        )

                        if (!folder.exists()) {
                            folder.mkdirs()
                        }

                        val file = File(
                            folder,
                            "REALCAM_${System.currentTimeMillis()}.jpg"
                        )

                        val options =
                            ImageCapture.OutputFileOptions.Builder(file).build()

                        capture.takePicture(
                            options,
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageSavedCallback {

                                override fun onImageSaved(
                                    output: ImageCapture.OutputFileResults
                                ) {
                                    status = "Foto tersimpan"
                                }

                                override fun onError(
                                    exception: ImageCaptureException
                                ) {
                                    status = "Gagal mengambil foto"
                                }
                            }
                        )
                    } else {
                        status = "Kamera belum siap"
                    }
                },
                shape = CircleShape,
                modifier = Modifier.size(76.dp)
            ) {
                Text("●")
            }

            TextButton(
                onClick = {
                    facing =
                        if (facing == CameraSelector.LENS_FACING_BACK) {
                            CameraSelector.LENS_FACING_FRONT
                        } else {
                            CameraSelector.LENS_FACING_BACK
                        }
                }
            ) {
                Text(
                    "FLIP",
                    color = Color.White
                )
            }
        }

        Text(
            "Original By M.RAFFA ALFARIZQI",
            color = Color.Gray,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(10.dp),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
fun CameraPreview(
    facing: Int,
    flashEnabled: Boolean,
    onCaptureReady: (ImageCapture) -> Unit,
    onCameraError: (String) -> Unit
) {
    val context = LocalContext.current

    val lifecycleOwner =
        androidx.lifecycle.compose.LocalLifecycleOwner.current

    val previewView = remember {
        PreviewView(context)
    }

    val latestOnCaptureReady by rememberUpdatedState(onCaptureReady)
    val latestOnCameraError by rememberUpdatedState(onCameraError)

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = {
            previewView
        }
    )

    DisposableEffect(
        previewView,
        facing,
        flashEnabled,
        lifecycleOwner
    ) {
        var active = true
        var boundProvider: ProcessCameraProvider? = null

        val cameraProviderFuture =
            ProcessCameraProvider.getInstance(context)

        cameraProviderFuture.addListener({

            if (!active) {
                return@addListener
            }

            try {
                val cameraProvider = cameraProviderFuture.get()
                boundProvider = cameraProvider

                cameraProvider.unbindAll()

                val preview = Preview.Builder()
                    .build()
                    .also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }

                val capture = ImageCapture.Builder()
                    .setCaptureMode(
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                    )
                    .setFlashMode(
                        if (flashEnabled) {
                            ImageCapture.FLASH_MODE_ON
                        } else {
                            ImageCapture.FLASH_MODE_OFF
                        }
                    )
                    .build()

                val selector = CameraSelector.Builder()
                    .requireLensFacing(facing)
                    .build()

                val camera = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    capture
                )

                if (flashEnabled && !camera.cameraInfo.hasFlashUnit()) {
                    latestOnCameraError(
                        "Flash tidak tersedia pada kamera ini"
                    )
                } else {
                    latestOnCameraError("REALCAM V1.0")
                }

                latestOnCaptureReady(capture)

            } catch (exception: Exception) {
                latestOnCameraError(
                    "Kamera gagal dibuka: ${
                        exception.localizedMessage ?: "unknown"
                    }"
                )
            }

        }, ContextCompat.getMainExecutor(context))

        onDispose {
            active = false
            boundProvider?.unbindAll()
        }
    }
}
