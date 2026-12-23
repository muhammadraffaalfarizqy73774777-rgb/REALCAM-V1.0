package com.raffa.realcam

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Black = Color(0xFF090A0C)
private val Panel = Color(0xCC111318)
private val SoftWhite = Color(0xFFF4F5F7)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Black, surface = Panel, primary = SoftWhite,
                onPrimary = Black, onBackground = SoftWhite, onSurface = SoftWhite
            )) { CameraHome() }
        }
    }
}

@Composable
private fun CameraHome() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var permission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permission = it
    }
    var facing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var flash by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    LaunchedEffect(Unit) {
        if (!permission) permissionRequest.launch(Manifest.permission.CAMERA)
    }

    DisposableEffect(permission, facing, flash, owner) {
        if (permission) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                try {
                    val provider = future.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val imageCapture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .setFlashMode(flash)
                        .build()
                    val selector = CameraSelector.Builder().requireLensFacing(facing).build()
                    provider.unbindAll()
                    provider.bindToLifecycle(owner, selector, preview, imageCapture)
                    capture = imageCapture
                } catch (e: Exception) {
                    Toast.makeText(context, "Kamera tidak tersedia: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }, ContextCompat.getMainExecutor(context))
        } else {
            capture = null
        }
        onDispose { capture = null }
    }

    Box(Modifier.fillMaxSize().background(Black)) {
        if (permission) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.10f)))
        } else {
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("REALCAM", fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(Modifier.height(12.dp))
                Text("Izin kamera diperlukan untuk menggunakan REALCAM.", color = Color.LightGray)
                Spacer(Modifier.height(18.dp))
                Button(onClick = { permissionRequest.launch(Manifest.permission.CAMERA) }) {
                    Text("IZINKAN KAMERA")
                }
            }
        }

        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("REALCAM", fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.7.sp)
                    Spacer(Modifier.width(9.dp))
                    Box(Modifier.size(5.dp).clip(CircleShape).background(Color(0xFF9BD6A6)))
                    Spacer(Modifier.width(6.dp))
                    Text("LIVE", fontSize = 9.sp, color = Color.LightGray, letterSpacing = 1.sp)
                }
                Row(
                    Modifier.clip(RoundedCornerShape(28.dp)).background(Panel)
                        .clickable {
                            flash = when (flash) {
                                ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                                ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                                else -> ImageCapture.FLASH_MODE_AUTO
                            }
                        }.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        when (flash) {
                            ImageCapture.FLASH_MODE_ON -> Icons.Default.FlashOn
                            ImageCapture.FLASH_MODE_OFF -> Icons.Default.FlashOff
                            else -> Icons.Default.FlashAuto
                        }, contentDescription = "Flash", modifier = Modifier.size(19.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(when (flash) {
                        ImageCapture.FLASH_MODE_ON -> "ON"
                        ImageCapture.FLASH_MODE_OFF -> "OFF"
                        else -> "AUTO"
                    }, fontSize = 10.sp)
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                        .background(Panel).padding(vertical = 13.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text("PHOTO", fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Spacer(Modifier.width(24.dp))
                    Text("VIDEO", fontSize = 11.sp, color = Color.Gray)
                    Spacer(Modifier.width(24.dp))
                    Text("PRO", fontSize = 11.sp, color = Color.Gray)
                    Spacer(Modifier.width(24.dp))
                    Text("NIGHT", fontSize = 11.sp, color = Color.Gray)
                }
                Spacer(Modifier.height(22.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(52.dp).clip(CircleShape).background(Panel), contentAlignment = Alignment.Center) {
                        Text("RECENT", fontSize = 8.sp, color = Color.LightGray)
                    }
                    Box(
                        Modifier.size(78.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.28f))
                            .padding(6.dp).clip(CircleShape).background(Color.White)
                            .clickable(enabled = capture != null) {
                                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                val values = ContentValues().apply {
                                    put(MediaStore.MediaColumns.DISPLAY_NAME, "REALCAM_$stamp.jpg")
                                    put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/REALCAM")
                                }
                                val output = ImageCapture.OutputFileOptions.Builder(
                                    context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
                                ).build()
                                capture?.takePicture(output, ContextCompat.getMainExecutor(context),
                                    object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                                            Toast.makeText(context, "Foto tersimpan di Pictures/REALCAM", Toast.LENGTH_SHORT).show()
                                        }
                                        override fun onError(exception: ImageCaptureException) {
                                            Toast.makeText(context, "Gagal mengambil foto: ${exception.message}", Toast.LENGTH_LONG).show()
                                        }
                                    })
                            }
                    )
                    Box(
                        Modifier.size(52.dp).clip(CircleShape).background(Panel)
                            .clickable(enabled = permission) {
                                facing = if (facing == CameraSelector.LENS_FACING_BACK)
                                    CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                            }, contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.FlipCameraAndroid, contentDescription = "Ganti kamera")
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("V1.0  •  ORIGINAL BY M.RAFFA ALFARIZQI",
                    color = Color.White.copy(alpha = 0.48f), fontSize = 9.sp, letterSpacing = 1.sp)
            }
        }
    }
}
