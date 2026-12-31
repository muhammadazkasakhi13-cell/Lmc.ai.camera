package com.example.gcamclone

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageFormat
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.RggbChannelVector
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import java.io.ByteArrayOutputStream
import kotlin.math.pow

class Camera2Manager(
    private val context: Context,
    private val textureView: TextureView,
    private val onPhotoCaptured: (Bitmap) -> Unit,
    private val onError: (String) -> Unit
) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewRequestBuilder: CaptureRequest.Builder? = null
    private var imageReader: ImageReader? = null

    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null

    private var currentCameraId: String = "0"
    var currentConfig: CameraConfig = CameraConfig()

    fun startBackgroundThread() {
        backgroundThread = HandlerThread("CameraBackground").also { it.start() }
        backgroundHandler = Handler(backgroundThread!!.looper)
    }

    fun stopBackgroundThread() {
        backgroundThread?.quitSafely()
        try {
            backgroundThread?.join()
            backgroundThread = null
            backgroundHandler = null
        } catch (e: InterruptedException) {
            onError(e.message ?: "Thread error")
        }
    }

    @SuppressLint("MissingPermission")
    fun openCamera(cameraId: String = "0") {
        currentCameraId = cameraId
        try {
            val characteristics = cameraManager.getCameraCharacteristics(cameraId)
            val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val largestJpeg = map?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width * it.height }
            val width = largestJpeg?.width ?: 1920
            val height = largestJpeg?.height ?: 1080

            imageReader = ImageReader.newInstance(width, height, ImageFormat.JPEG, 2).apply {
                setOnImageAvailableListener({ reader ->
                    val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                    val buffer = image.planes[0].buffer
                    val bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)
                    image.close()

                    val rawBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    val processedBitmap = applyLibPatcher(rawBitmap, currentConfig)
                    onPhotoCaptured(processedBitmap)
                }, backgroundHandler)
            }

            cameraManager.openCamera(cameraId, stateCallback, backgroundHandler)
        } catch (e: Exception) {
            onError("Gagal membuka kamera: ${e.message}")
        }
    }

    private val stateCallback = object : CameraDevice.StateCallback() {
        override fun onOpened(camera: CameraDevice) {
            cameraDevice = camera
            createCameraPreviewSession()
        }

        override fun onDisconnected(camera: CameraDevice) {
            camera.close()
            cameraDevice = null
        }

        override fun onError(camera: CameraDevice, error: Int) {
            camera.close()
            cameraDevice = null
            onError("Camera error code: $error")
        }
    }

    private fun createCameraPreviewSession() {
        try {
            val texture = textureView.surfaceTexture ?: return
            texture.setDefaultBufferSize(1280, 720)
            val previewSurface = Surface(texture)
            val captureSurface = imageReader?.surface ?: return

            previewRequestBuilder = cameraDevice?.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            previewRequestBuilder?.addTarget(previewSurface)

            cameraDevice?.createCaptureSession(
                listOf(previewSurface, captureSurface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null) return
                        captureSession = session
                        updatePreviewSettings(currentConfig)
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        onError("Konfigurasi sesi kamera gagal")
                    }
                },
                backgroundHandler
            )
        } catch (e: Exception) {
            onError("Preview error: ${e.message}")
        }
    }

    fun updatePreviewSettings(config: CameraConfig) {
        currentConfig = config
        val builder = previewRequestBuilder ?: return
        val session = captureSession ?: return

        try {
            // Kontrol Exposure (ISO & Shutter Speed)
            if (config.isManualExposure) {
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                builder.set(CaptureRequest.SENSOR_SENSITIVITY, config.iso)
                builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, config.shutterSpeedNs)
            } else {
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            }

            // Kontrol Fokus Manual
            if (config.isManualFocus) {
                builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, config.focusDistance)
            } else {
                builder.set(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
            }

            // Kontrol White Balance (Kelvin ke RGB Gain sederhana)
            if (config.isManualWb) {
                builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
                builder.set(
                    CaptureRequest.COLOR_CORRECTION_MODE,
                    CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX
                )
                builder.set(
                    CaptureRequest.COLOR_CORRECTION_GAINS,
                    kelvinToRggbGains(config.whiteBalanceKelvin)
                )
            } else {
                builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
            }

            session.setRepeatingRequest(builder.build(), null, backgroundHandler)
        } catch (e: Exception) {
            onError("Update setting error: ${e.message}")
        }
    }

    fun takePicture() {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val captureSurface = imageReader?.surface ?: return

        try {
            val captureBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
            captureBuilder.addTarget(captureSurface)

            if (currentConfig.isManualExposure) {
                captureBuilder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                captureBuilder.set(CaptureRequest.SENSOR_SENSITIVITY, currentConfig.iso)
                captureBuilder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, currentConfig.shutterSpeedNs)
            } else {
                captureBuilder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            }

            if (currentConfig.isManualFocus) {
                captureBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                captureBuilder.set(CaptureRequest.LENS_FOCUS_DISTANCE, currentConfig.focusDistance)
            }

            if (currentConfig.isManualWb) {
                captureBuilder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
                captureBuilder.set(
                    CaptureRequest.COLOR_CORRECTION_GAINS,
                    kelvinToRggbGains(currentConfig.whiteBalanceKelvin)
                )
            }

            session.capture(captureBuilder.build(), null, backgroundHandler)
        } catch (e: Exception) {
            onError("Gagal mengambil foto: ${e.message}")
        }
    }

    private fun kelvinToRggbGains(kelvin: Int): RggbChannelVector {
        val temp = kelvin.coerceIn(2000, 10000) / 100f
        val r = if (temp <= 66) 2.0f else (329.69873f * (temp - 60).pow(-0.13320476f) / 128f).coerceIn(1f, 3f)
        val b = if (temp >= 66) 2.0f else if (temp <= 19) 1.0f else (138.51773f * kotlin.math.ln(temp - 10) / 128f).coerceIn(1f, 3f)
        return RggbChannelVector(r, 1.0f, 1.0f, b)
    }

    private fun applyLibPatcher(source: Bitmap, config: CameraConfig): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint()

        // Matrix untuk Saturation & Contrast
        val cm = ColorMatrix()
        cm.setSaturation(config.saturation)

        val scale = config.contrast
        val translate = (-0.5f * scale + 0.5f) * 255f
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                scale, 0f, 0f, 0f, translate,
                0f, scale, 0f, 0f, translate,
                0f, 0f, scale, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        cm.postConcat(contrastMatrix)

        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return result
    }

    fun closeCamera() {
        captureSession?.close()
        captureSession = null
        cameraDevice?.close()
        cameraDevice = null
        imageReader?.close()
        imageReader = null
    }
}
