package com.justagallery.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Takes one still photo with the front camera and no preview, using the framework Camera2 API. Only used by the
 * Vault's optional Intruder Selfie, after wrong PIN attempts, while the Vault screen is open. The caller checks the
 * camera permission first.
 */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
object IntruderCamera {
    suspend fun capture(context: Context): ByteArray? =
        withTimeoutOrNull(8000L) { runCatching { shoot(context) }.getOrNull() }

    private suspend fun shoot(context: Context): ByteArray? = suspendCancellableCoroutine { cont ->
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        }
        if (id == null) { cont.resume(null); return@suspendCancellableCoroutine }
        val chars = manager.getCameraCharacteristics(id)
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG)
        val yuvSizes = map?.getOutputSizes(ImageFormat.YUV_420_888)
        val still = jpegSizes?.filter { it.width >= 960 }?.minByOrNull { it.width * it.height }
            ?: jpegSizes?.maxByOrNull { it.width * it.height }
        val frame = yuvSizes?.filter { it.width >= 640 }?.minByOrNull { it.width * it.height }
            ?: yuvSizes?.minByOrNull { it.width * it.height }
        if (still == null || frame == null) { cont.resume(null); return@suspendCancellableCoroutine }

        val thread = HandlerThread("vault-intruder").apply { start() }
        val handler = Handler(thread.looper)
        val jpegReader = ImageReader.newInstance(still.width, still.height, ImageFormat.JPEG, 2)
        val frameReader = ImageReader.newInstance(frame.width, frame.height, ImageFormat.YUV_420_888, 2)
        var camera: CameraDevice? = null
        var finished = false
        fun finish(bytes: ByteArray?) {
            if (finished) return
            finished = true
            runCatching { camera?.close() }
            runCatching { jpegReader.close() }
            runCatching { frameReader.close() }
            thread.quitSafely()
            if (cont.isActive) cont.resume(bytes)
        }
        cont.invokeOnCancellation { finish(null) }
        // The preview frames only exist so the exposure settles; they are thrown away at once
        frameReader.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, handler)
        jpegReader.setOnImageAvailableListener({ reader ->
            val image = reader.acquireLatestImage()
            if (image != null) {
                val buffer = image.planes[0].buffer
                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)
                image.close()
                finish(bytes)
            }
        }, handler)
        try {
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    camera = device
                    try {
                        device.createCaptureSession(listOf(frameReader.surface, jpegReader.surface),
                            object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(session: CameraCaptureSession) {
                                    try {
                                        val preview = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                                            .apply { addTarget(frameReader.surface) }
                                        session.setRepeatingRequest(preview.build(), null, handler)
                                        handler.postDelayed({
                                            try {
                                                val shot = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                                    addTarget(jpegReader.surface)
                                                    set(CaptureRequest.JPEG_ORIENTATION, chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270)
                                                    set(CaptureRequest.JPEG_QUALITY, 85.toByte())
                                                }
                                                session.capture(shot.build(), null, handler)
                                            } catch (e: Throwable) { finish(null) }
                                        }, 700L)
                                    } catch (e: Throwable) { finish(null) }
                                }
                                override fun onConfigureFailed(session: CameraCaptureSession) { finish(null) }
                            }, handler)
                    } catch (e: Throwable) { finish(null) }
                }
                override fun onDisconnected(device: CameraDevice) { camera = device; finish(null) }
                override fun onError(device: CameraDevice, error: Int) { camera = device; finish(null) }
            }, handler)
        } catch (e: Throwable) {
            finish(null)
        }
    }
}
