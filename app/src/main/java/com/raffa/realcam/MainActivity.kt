package com.raffa.realcam

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color.Black
                ) {
                    RealCamApp()
                }
            }
        }
    }
}

private data class RealCamLook(
    val name: String,
    val lut: CubeLut
)

@Composable
fun RealCamApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var cameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            cameraPermission = granted
        }

    LaunchedEffect(Unit) {
        if (!cameraPermission) {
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

    var activeCamera by remember {
        mutableStateOf<Camera?>(null)
    }

    var lutPreview by remember {
        mutableStateOf<LutCameraPreview?>(null)
    }

    var selectedLook by remember {
        mutableStateOf("Natural")
    }

    var intensity by remember {
        mutableFloatStateOf(100f)
    }

    var status by remember {
        mutableStateOf("READY")
    }

    var capturing by remember {
        mutableStateOf(false)
    }

    val looks = remember {
        listOf(
            "Natural",
            "Cinematic",
            "Vintage",
            "B&W",
            "Portrait"
        ).map { name ->
            RealCamLook(
                name = name,
                lut = createLookLut(name)
            )
        }
    }

    val activeLook = looks.first { it.name == selectedLook }

    LaunchedEffect(lutPreview, activeLook) {
        lutPreview?.setLut(activeLook.lut)
    }

    LaunchedEffect(lutPreview, intensity) {
        lutPreview?.setLutIntensity(intensity / 100f)
    }

    // CameraX setup.
    DisposableEffect(
        cameraPermission,
        facing,
        flashEnabled,
        lifecycleOwner,
        lutPreview
    ) {
        if (!cameraPermission || lutPreview == null) {
            imageCapture = null
            activeCamera = null
            onDispose { }
        } else {
            var active = true
            var provider: ProcessCameraProvider? = null
            var previewUseCase: Preview? = null
            var captureUseCase: ImageCapture? = null

            val previewView = lutPreview!!
            val future = ProcessCameraProvider.getInstance(context)

            future.addListener({
                if (!active) return@addListener

                try {
                    val cameraProvider = future.get()
                    provider = cameraProvider

                    cameraProvider.unbindAll()

                    val preview = Preview.Builder()
                        .build()
                        .also {
                            it.setSurfaceProvider(previewView)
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

                    if (!active) {
                        cameraProvider.unbind(preview, capture)
                        return@addListener
                    }

                    previewUseCase = preview
                    captureUseCase = capture

                    imageCapture = capture
                    activeCamera = camera

                    status = if (
                        flashEnabled &&
                        !camera.cameraInfo.hasFlashUnit()
                    ) {
                        "FLASH UNAVAILABLE"
                    } else {
                        "CAMERA READY"
                    }
                } catch (exception: Exception) {
                    imageCapture = null
                    activeCamera = null
                    status = "CAMERA ERROR: ${
                        exception.localizedMessage ?: "unknown"
                    }"
                }
            }, ContextCompat.getMainExecutor(context))

            onDispose {
                active = false
                imageCapture = null
                activeCamera = null

                val currentProvider = provider
                val currentPreview = previewUseCase
                val currentCapture = captureUseCase

                if (
                    currentProvider != null &&
                    currentPreview != null &&
                    currentCapture != null
                ) {
                    currentProvider.unbind(
                        currentPreview,
                        currentCapture
                    )
                }
            }
        }
    }

    // OpenGL lifecycle.
    val latestPreview by rememberUpdatedState(lutPreview)

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> latestPreview?.onResume()
                Lifecycle.Event.ON_PAUSE -> latestPreview?.onPause()
                else -> Unit
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        if (
            lifecycleOwner.lifecycle.currentState.isAtLeast(
                Lifecycle.State.RESUMED
            )
        ) {
            latestPreview?.onResume()
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            latestPreview?.onPause()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050505))
    ) {
        // TOP HUD.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "REALCAM",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp
                )

                Text(
                    text = "V1.0 • ORIGINAL CAMERA",
                    color = Color(0xFF929292),
                    fontSize = 9.sp,
                    letterSpacing = 1.sp
                )
            }

            Text(
                text = status,
                color = if (status.contains("ERROR")) {
                    Color(0xFFFF7070)
                } else {
                    Color.LightGray
                },
                fontSize = 10.sp
            )
        }

        // CAMERA PREVIEW.
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black)
        ) {
            if (cameraPermission) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { viewContext ->
                        LutCameraPreview(viewContext).also { view ->
                            lutPreview = view
                            view.setLut(activeLook.lut)
                            view.setLutIntensity(intensity / 100f)

                            if (
                                lifecycleOwner.lifecycle.currentState
                                    .isAtLeast(Lifecycle.State.RESUMED)
                            ) {
                                view.onResume()
                            }
                        }
                    },
                    update = { view ->
                        if (lutPreview !== view) {
                            lutPreview = view
                        }

                        view.setLut(activeLook.lut)
                        view.setLutIntensity(intensity / 100f)
                    }
                )

                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(14.dp)
                ) {
                    Text(
                        text = "● LIVE PREVIEW",
                        color = Color.White,
                        fontSize = 9.sp
                    )

                    Text(
                        text = selectedLook.uppercase(Locale.ROOT),
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = "REALCAM",
                    color = Color.White.copy(alpha = 0.35f),
                    fontSize = 10.sp,
                    letterSpacing = 3.sp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(14.dp)
                )
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "IZIN KAMERA DIPERLUKAN",
                        color = Color.White
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Button(
                        onClick = {
                            permissionLauncher.launch(
                                Manifest.permission.CAMERA
                            )
                        }
                    ) {
                        Text("BERI IZIN")
                    }
                }
            }
        }

        // LUT PANEL.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF101010))
                .padding(horizontal = 16.dp, vertical = 9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "IMAGE LOOK / LUT",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )

                Text(
                    text = "${intensity.toInt()}%",
                    color = Color.LightGray,
                    fontSize = 10.sp
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                looks.forEach { look ->
                    FilterChip(
                        selected = selectedLook == look.name,
                        onClick = {
                            selectedLook = look.name
                        },
                        label = {
                            Text(
                                text = look.name,
                                fontSize = 11.sp
                            )
                        }
                    )
                }
            }

            Slider(
                value = intensity,
                onValueChange = {
                    intensity = it
                },
                valueRange = 0f..100f,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp)
            )
        }

        // CAMERA CONTROLS.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF080808))
                .padding(horizontal = 22.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    flashEnabled = !flashEnabled
                },
                enabled = imageCapture != null
            ) {
                Icon(
                    imageVector = if (flashEnabled) {
                        Icons.Filled.FlashOn
                    } else {
                        Icons.Filled.FlashOff
                    },
                    contentDescription = "Flash",
                    tint = if (flashEnabled) {
                        Color(0xFFFFD166)
                    } else {
                        Color.White
                    },
                    modifier = Modifier.size(25.dp)
                )
            }

            Button(
                onClick = {
                    val capture = imageCapture

                    if (capture == null || capturing) {
                        status = "CAMERA NOT READY"
                    } else {
                        capturing = true
                        status = "CAPTURING..."

                        saveCapturedPhoto(
                            context = context,
                            capture = capture,
                            onSaved = {
                                capturing = false
                                status = it
                            },
                            onError = {
                                capturing = false
                                status = it
                            }
                        )
                    }
                },
                enabled = imageCapture != null && !capturing,
                shape = CircleShape,
                modifier = Modifier.size(70.dp),
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Color.Black,
                    disabledContainerColor = Color(0xFF555555)
                )
            ) {
                Icon(
                    imageVector = Icons.Filled.CameraAlt,
                    contentDescription = "Take photo",
                    modifier = Modifier.size(30.dp)
                )
            }

            IconButton(
                onClick = {
                    facing = if (
                        facing == CameraSelector.LENS_FACING_BACK
                    ) {
                        CameraSelector.LENS_FACING_FRONT
                    } else {
                        CameraSelector.LENS_FACING_BACK
                    }

                    status = "SWITCHING CAMERA..."
                },
                enabled = cameraPermission
            ) {
                Icon(
                    imageVector = Icons.Filled.FlipCameraAndroid,
                    contentDescription = "Switch camera",
                    tint = Color.White,
                    modifier = Modifier.size(25.dp)
                )
            }
        }

        Text(
            text = "Original By M.RAFFA ALFARIZQI",
            color = Color(0xFF777777),
            fontSize = 9.sp,
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF080808))
                .padding(bottom = 10.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

/**
 * Membuat LUT 3D bawaan untuk setiap image look REALCAM.
 * Susunan data: red berubah paling cepat, lalu green, lalu blue.
 */
private fun createLookLut(
    name: String,
    size: Int = 17
): CubeLut {
    require(size in 2..64)

    val values = FloatArray(size * size * size * 3)
    var position = 0

    for (b in 0 until size) {
        for (g in 0 until size) {
            for (r in 0 until size) {
                val red = r.toFloat() / (size - 1)
                val green = g.toFloat() / (size - 1)
                val blue = b.toFloat() / (size - 1)

                val output = when (name) {
                    "Cinematic" -> {
                        val contrast = 1.12f
                        val saturation = 0.88f
                        val rr = ((red - 0.5f) * contrast + 0.5f)
                        val gg = ((green - 0.5f) * contrast + 0.5f)
                        val bb = ((blue - 0.5f) * contrast + 0.5f)
                        val luminance =
                            0.2126f * rr + 0.7152f * gg + 0.0722f * bb

                        floatArrayOf(
                            luminance + (rr - luminance) * saturation + 0
