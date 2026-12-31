package com.example.gcamclone

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions

class AISceneAnalyzer(
    private val onSceneDetected: (sceneName: String, recommendedConfig: CameraConfig) -> Unit
) {
    private val labeler = ImageLabeling.getClient(
        ImageLabelerOptions.Builder()
            .setConfidenceThreshold(0.65f)
            .build()
    )

    private var lastAnalyzedTime = 0L

    fun analyzeFrame(bitmap: Bitmap, currentConfig: CameraConfig) {
        if (!currentConfig.aiSceneEnabled) return

        val now = System.currentTimeMillis()
        // Batasi analisis maksimal 1 kali per detik agar performa tetap ringan
        if (now - lastAnalyzedTime < 1000L) return
        lastAnalyzedTime = now

        val image = InputImage.fromBitmap(bitmap, 0)
        labeler.process(image)
            .addOnSuccessListener { labels ->
                val topLabel = labels.firstOrNull()?.text?.lowercase() ?: return@addOnSuccessListener

                val (sceneName, newConfig) = when {
                    topLabel.contains("night") || topLabel.contains("dark") || topLabel.contains("moon") -> {
                        "Night / Low Light" to currentConfig.copy(
                            iso = 1600,
                            shutterSpeedNs = 100_000_000L, // 1/10s
                            sharpness = 0.8f,
                            contrast = 1.15f,
                            saturation = 1.1f
                        )
                    }
                    topLabel.contains("sky") || topLabel.contains("tree") || topLabel.contains("mountain") || topLabel.contains("nature") -> {
                        "Landscape / Alam" to currentConfig.copy(
                            iso = 100,
                            shutterSpeedNs = 2_000_000L,   // 1/500s
                            sharpness = 1.3f,
                            contrast = 1.2f,
                            saturation = 1.35f
                        )
                    }
                    topLabel.contains("food") || topLabel.contains("dish") || topLabel.contains("meal") -> {
                        "Food / Kuliner" to currentConfig.copy(
                            whiteBalanceKelvin = 4800,
                            sharpness = 1.2f,
                            contrast = 1.15f,
                            saturation = 1.4f
                        )
                    }
                    topLabel.contains("person") || topLabel.contains("face") || topLabel.contains("selfie") -> {
                        "Portrait / Orang" to currentConfig.copy(
                            whiteBalanceKelvin = 5600,
                            sharpness = 0.9f,
                            contrast = 1.05f,
                            saturation = 1.05f
                        )
                    }
                    else -> {
                        "Auto ($topLabel)" to currentConfig.copy(
                            sharpness = 1.0f,
                            contrast = 1.05f,
                            saturation = 1.1f
                        )
                    }
                }
                onSceneDetected(sceneName, newConfig)
            }
    }

    fun close() {
        labeler.close()
    }
}
