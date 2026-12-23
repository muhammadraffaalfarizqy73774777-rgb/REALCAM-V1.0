
package com.raffa.realcam

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.text.style.TextAlign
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
import kotlin.math.pow

private const val APP_FOLDER = "REALCAM"

private val BackgroundColor = Color(0xFF050505)
private val PanelColor = Color(0xFF101010)
private val MutedColor = Color(0xFF929292)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Color.Black,
                    surface = PanelColor,
                    primary = Color.White
                )
            ) {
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
            permissionLauncher.launch(
                Manifest.permission.CAMERA
            )
        }
    }

    var facing by remember {
        mutableIntStateOf(
            CameraSelector.LENS_FACING_BACK
        )
    }

    var flashEnabled by remember {
        mutableStateOf(false)
    }

    var imageCapture by remember {
        mutableStateOf<ImageCapture?>(null)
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

    val activeLook = looks.first {
        it.name == selectedLook
    }

    // Update the active LUT.
    LaunchedEffect(lutPreview, activeLook) {
        lutPreview?.setLut(activeLook.lut)
    }

    // Update LUT intensity.
    LaunchedEffect(lutPreview, intensity) {
        lutPreview?.setLutIntensity(
            intensity / 100f
        )
    }

    // CameraX binding.
    DisposableEffect(
        cameraPermission,
        facing,
        flashEnabled,
        lifecycleOwner,
        lutPreview
    ) {

        val previewView = lutPreview

        if (!cameraPermission || previewView == null) {

            imageCapture = null

            onDispose { }

        } else {

            var effectActive = true
            var cameraProvider: ProcessCameraProvider? = null
            var boundPreview: Preview? = null
            var boundCapture: ImageCapture? = null

            imageCapture = null

            val cameraFuture =
                ProcessCameraProvider.getInstance(context)

            cameraFuture.addListener({

                if (!effectActive) {
                    return@addListener
                }

                try {

                    val provider = cameraFuture.get()
                    cameraProvider = provider

                    provider.unbindAll()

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

                    val selector =
                        CameraSelector.Builder()
                            .requireLensFacing(facing)
                            .build()

                    provider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        preview,
                        capture
                    )

                    if (!effectActive) {
                        provider.unbind(preview, capture)
                        return@addListener
                    }

                    boundPreview = preview
                    boundCapture = capture
                    imageCapture = capture

                    status = "CAMERA READY"

                } catch (error: Exception) {

                    imageCapture = null

                    status = "CAMERA ERROR: ${
                        error.localizedMessage ?: "Unknown error"
                    }"
                }

            }, ContextCompat.getMainExecutor(context))

            onDispose {

                effectActive = false
                imageCapture = null

                val provider = cameraProvider
                val preview = boundPreview
                val capture = boundCapture

                if (
                    provider != null &&
                    preview != null &&
                    capture != null
                ) {
                    provider.unbind(preview, capture)
                }
            }
        }
    }

    // OpenGL preview lifecycle.
    DisposableEffect(lifecycleOwner, lutPreview) {

        val previewView = lutPreview

        val observer = LifecycleEventObserver { _, event ->

            when (event) {

                Lifecycle.Event.ON_RESUME -> {
                    previewView?.onResume()
                }

                Lifecycle.Event.ON_PAUSE -> {
                    previewView?.onPause()
                }

                else -> Unit
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        if (
            lifecycleOwner.lifecycle.currentState.isAtLeast(
                Lifecycle.State.RESUMED
            )
        ) {
            previewView?.onResume()
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            previewView?.onPause()
        }
    }

    // Main interface.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BackgroundColor)
    ) {

        // HEADER.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 20.dp,
                    vertical = 13.dp
                ),
            horizontalArrangement =
                Arrangement.SpaceBetween,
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
                    color = MutedColor,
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

                            view.setLutIntensity(
                                intensity / 100f
                            )
                        }
                    },

                    update = { view ->

                        if (lutPreview !== view) {
                            lutPreview = view
                        }

                        view.setLut(activeLook.lut)

                        view.setLutIntensity(
                            intensity / 100f
                        )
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

                    Spacer(
                        modifier = Modifier.height(10.dp)
                    )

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
                .background(PanelColor)
                .padding(
                    horizontal = 16.dp,
                    vertical = 9.dp
                )
        ) {

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement =
                    Arrangement.SpaceBetween,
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
                    .horizontalScroll(
                        rememberScrollState()
                    ),
                horizontalArrangement =
                    Arrangement.spacedBy(7.dp)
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
                .padding(
                    horizontal = 22.dp,
                    vertical = 12.dp
                ),
            horizontalArrangement =
                Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {

            // FLASH.
            IconButton(
                onClick = {
                    flashEnabled = !flashEnabled
                },
                enabled = imageCapture != null && !capturing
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

            // SHUTTER.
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

                            onSaved = { message ->
                                capturing = false
                                status = message
                            },

                            onError = { message ->
                                capturing = false
                                status = message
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

            // SWITCH CAMERA.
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
                enabled = cameraPermission && !capturing
            ) {

                Icon(
                    imageVector = Icons.Filled.FlipCameraAndroid,
                    contentDescription = "Switch camera",
                    tint = Color.White,
                    modifier = Modifier.size(25.dp)
                )
            }
        }

        // FOOTER.
        Text(
            text = "Original By M.RAFFA ALFARIZQI",
            color = Color(0xFF777777),
            fontSize = 9.sp,
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF080808))
                .padding(bottom = 10.dp),
            textAlign = TextAlign.Center
        )
    }
}

// ============================================================
// PHOTO SAVING
// ============================================================

private fun saveCapturedPhoto(
    context: Context,
    capture: ImageCapture,
    onSaved: (String) -> Unit,
    onError: (String) -> Unit
) {

    val timestamp = SimpleDateFormat(
        "yyyyMMdd_HHmmss",
        Locale.US
    ).format(Date())

    val fileName = "REALCAM_$timestamp.jpg"

    val outputOptions: ImageCapture.OutputFileOptions

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(
                                MediaStore.Images.Media.RELATIVE_PATH,
                "${Environment.DIRECTORY_PICTURES}/$APP_FOLDER"
            )
        }

        outputOptions =
            ImageCapture.OutputFileOptions.Builder(
                context.contentResolver,
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values
            ).build()

    } else {

        val picturesDir = File(
            context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
            APP_FOLDER
        )

        if (!picturesDir.exists()) {
            picturesDir.mkdirs()
        }

        val photoFile = File(picturesDir, fileName)

        outputOptions =
            ImageCapture.OutputFileOptions.Builder(photoFile)
                .build()
    }

    capture.takePicture(
        outputOptions,
        ContextCompat.getMainExecutor(context),
        object : ImageCapture.OnImageSavedCallback {

            override fun onImageSaved(
                output: ImageCapture.OutputFileResults
            ) {
                onSaved("PHOTO SAVED: $fileName")
            }

            override fun onError(
                exception: ImageCaptureException
            ) {
                onError(
                    "SAVE ERROR: ${
                        exception.localizedMessage ?: "Unknown error"
                    }"
                )
            }
        }
    )
}
// ============================================================
// LUT GENERATOR
// ============================================================

private fun createLookLut(name: String): CubeLut {

    val size = 17
    val values = FloatArray(size * size * size * 3)

    var index = 0

    for (b in 0 until size) {
        for (g in 0 until size) {
            for (r in 0 until size) {

                val red = r.toFloat() / (size - 1)
                val green = g.toFloat() / (size - 1)
                val blue = b.toFloat() / (size - 1)

                val output = when (name) {

                    "Natural" -> {
                        floatArrayOf(red, green, blue)
                    }

                    "Cinematic" -> {
                        floatArrayOf(
                            (red * 1.08f + 0.015f).coerceIn(0f, 1f),
                            (green * 0.98f + 0.008f).coerceIn(0f, 1f),
                            (blue * 0.92f + 0.025f).coerceIn(0f, 1f)
                        )
                    }

                    "Vintage" -> {
                        floatArrayOf(
                            (red * 0.92f + 0.08f).coerceIn(0f, 1f),
                            (green * 0.88f + 0.07f).coerceIn(0f, 1f),
                            (blue * 0.78f + 0.10f).coerceIn(0f, 1f)
                        )
                    }

                    "B&W" -> {
                        val gray =
                            (red * 0.299f +
                             green * 0.587f +
                             blue * 0.114f)

                        floatArrayOf(gray, gray, gray)
                    }

                    "Portrait" -> {
                        floatArrayOf(
                            (red * 1.04f + 0.015f).coerceIn(0f, 1f),
                            (green * 1.02f + 0.008f).coerceIn(0f, 1f),
                            (blue * 0.97f + 0.012f).coerceIn(0f, 1f)
                        )
                    }

                    else -> {
                        floatArrayOf(red, green, blue)
                    }
                }

                values[index++] = output[0]
                values[index++] = output[1]
                values[index++] = output[2]
            }
        }
    }

    return CubeLut(
        title = name,
        size = size,
        domainMin = floatArrayOf(0f, 0f, 0f),
        domainMax = floatArrayOf(1f, 1f, 1f),
        rgb = values
    )
}
