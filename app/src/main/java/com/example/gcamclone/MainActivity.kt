package com.example.gcamclone

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.TextureView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.io.OutputStream

class MainActivity : ComponentActivity() {

    private var camera2Manager: Camera2Manager? = null
    private var aiSceneAnalyzer: AISceneAnalyzer? = null

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val cameraGranted = permissions[Manifest.permission.CAMERA] ?: false
            if (!cameraGranted) {
                Toast.makeText(this, "Izin kamera diperlukan!", Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        checkAndRequestPermissions()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color.Black
                ) {
                    CameraScreen()
                }
            }
        }
    }

    private fun checkAndRequestPermissions() {
        val neededPermissions = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            neededPermissions.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        val toRequest = neededPermissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (toRequest.isNotEmpty()) {
            requestPermissionLauncher.launch(toRequest.toTypedArray())
        }
    }

    private fun saveBitmapToGallery(bitmap: Bitmap) {
        val filename = "LMC_AI_${System.currentTimeMillis()}.jpg"
        val fos: OutputStream?
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/LMC_AI")
                }
                val imageUri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                fos = imageUri?.let { contentResolver.openOutputStream(it) }
            } else {
                val imagesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                val imageFile = java.io.File(imagesDir, filename)
                fos = java.io.FileOutputStream(imageFile)
            }
            fos?.use {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)
            }
            runOnUiThread {
                Toast.makeText(this, "Foto tersimpan: $filename", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            runOnUiThread {
                Toast.makeText(this, "Gagal menyimpan foto: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Composable
    fun CameraScreen() {
        var config by remember { mutableStateOf(CameraConfig()) }
        var detectedScene by remember { mutableStateOf("AI Standby") }
        var showSettingsPanel by remember { mutableStateOf(false) }

        DisposableEffect(Unit) {
            aiSceneAnalyzer = AISceneAnalyzer { sceneName, recommendedConfig ->
                detectedScene = sceneName
                if (config.aiSceneEnabled && !config.isManualExposure) {
                    config = recommendedConfig
                    camera2Manager?.updatePreviewSettings(config)
                }
            }
            onDispose {
                aiSceneAnalyzer?.close()
                camera2Manager?.closeCamera()
                camera2Manager?.stopBackgroundThread()
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            // Viewfinder Camera2
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    TextureView(ctx).apply {
                        val manager = Camera2Manager(
                            context = ctx,
                            textureView = this,
                            onPhotoCaptured = { bitmap -> saveBitmapToGallery(bitmap) },
                            onError = { msg ->
                                runOnUiThread {
                                    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                        camera2Manager = manager
                        manager.startBackgroundThread()

                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                    manager.openCamera("0")
                                }
                            }

                            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}

                            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                manager.closeCamera()
                                return true
                            }

                            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
                                if (config.aiSceneEnabled) {
                                    bitmap?.let { frame ->
                                        aiSceneAnalyzer?.analyzeFrame(frame, config)
                                    }
                                }
                            }
                        }
                    }
                }
            )

            // Baris Atas: Indikator AI Scene & Tombol Pengaturan
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 40.dp, start = 16.dp, end = 16.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Black.copy(alpha = 0.6f),
                    modifier = Modifier.clickable {
                        config = config.copy(aiSceneEnabled = !config.aiSceneEnabled)
                        camera2Manager?.updatePreviewSettings(config)
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = "AI Scene",
                            tint = if (config.aiSceneEnabled) Color(0xFFFFD54F) else Color.Gray,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (config.aiSceneEnabled) detectedScene else "AI Off",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                IconButton(
                    onClick = { showSettingsPanel = !showSettingsPanel },
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f))
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Manual & Libpatcher",
                        tint = if (showSettingsPanel) Color(0xFFFFD54F) else Color.White
                    )
                }
            }

            // Panel Kontrol Manual & Libpatcher
            AnimatedVisibility(
                visible = showSettingsPanel,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 130.dp, start = 12.dp, end = 12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.85f))
                        .padding(14.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = "Kontrol Manual & Libpatcher",
                        color = Color(0xFFFFD54F),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    // Toggle Manual Exposure
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Manual ISO & Shutter", color = Color.White, fontSize = 12.sp)
                        Switch(
                            checked = config.isManualExposure,
                            onCheckedChange = {
                                config = config.copy(isManualExposure = it)
                                camera2Manager?.updatePreviewSettings(config)
                            }
                        )
                    }

                    if (config.isManualExposure) {
                        Text("ISO: ${config.iso}", color = Color.LightGray, fontSize = 11.sp)
                        Slider(
                            value = config.iso.toFloat(),
                            onValueChange = {
                                config = config.copy(iso = it.toInt())
                                camera2Manager?.updatePreviewSettings(config)
                            },
                            valueRange = 100f..3200f
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Contrast: ${"%.2f".format(config.contrast)}", color = Color.LightGray, fontSize = 11.sp)
                    Slider(
                        value = config.contrast,
                        onValueChange = {
                            config = config.copy(contrast = it)
                            camera2Manager?.updatePreviewSettings(config)
                        },
                        valueRange = 0.5f..2.0f
                    )

                    Text("Saturation: ${"%.2f".format(config.saturation)}", color = Color.LightGray, fontSize = 11.sp)
                    Slider(
                        value = config.saturation,
                        onValueChange = {
                            config = config.copy(saturation = it)
                            camera2Manager?.updatePreviewSettings(config)
                        },
                        valueRange = 0.0f..2.0f
                    )
                }
            }

            // Tombol Shutter di Bawah
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 36.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable {
                            camera2Manager?.takePicture()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = "Jepret",
                        tint = Color.Black,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }
    }
}
