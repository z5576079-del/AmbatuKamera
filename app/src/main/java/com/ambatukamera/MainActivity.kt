package com.ambatukamera

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.MediaActionSound
import android.net.Uri
import android.os.Bundle
import android.os.CountDownTimer
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Size
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.camera.view.video.AudioConfig
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.Executors
import kotlin.math.atan2

class MainActivity : ComponentActivity(), SensorEventListener {
    private lateinit var controller: LifecycleCameraController
    private lateinit var preview: PreviewView
    lateinit var filterLayer: FrameLayout
    private val worker = Executors.newSingleThreadExecutor()
    private val sound by lazy { MediaActionSound() }
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private var countdown: CountDownTimer? = null
    private var lastUri: Uri? = null

    var recording by mutableStateOf<Recording?>(null)
    var videoMode by mutableStateOf(false)
    var front by mutableStateOf(false)
    var mirror by mutableStateOf(true)
    var ratio by mutableIntStateOf(0)
    var flash by mutableIntStateOf(0)
    var timer by mutableIntStateOf(0)
    var filter by mutableIntStateOf(0)
    var grid by mutableStateOf(false)
    var level by mutableStateOf(false)
    var tilt by mutableFloatStateOf(0f)
    var status by mutableStateOf("")
    var exposure by mutableFloatStateOf(0.5f)
    var thumbnail by mutableStateOf<ImageBitmap?>(null)

    private val filters by lazy {
        listOf(
            "Asli" to null,
            "B&W" to ColorMatrix().apply { setSaturation(0f) },
            "Vivid" to ColorMatrix().apply { setSaturation(1.6f) },
            "Hangat" to scale(1.12f, 1.02f, 0.86f),
            "Dingin" to scale(0.88f, 1.0f, 1.15f),
            "Sepia" to ColorMatrix(floatArrayOf(
                .393f, .769f, .189f, 0f, 0f,
                .349f, .686f, .168f, 0f, 0f,
                .272f, .534f, .131f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f))
        )
    }

    private fun scale(r: Float, g: Float, b: Float) = ColorMatrix().apply { setScale(r, g, b, 1f) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (granted(Manifest.permission.CAMERA)) startCamera() else toast("Izin kamera dibutuhkan")
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    override fun onCreate(state: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        preview = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        filterLayer = FrameLayout(this).apply { addView(preview, MATCH_PARENT, MATCH_PARENT) }
        setContent { CameraScreen(this) }
        if (granted(Manifest.permission.CAMERA)) startCamera()
        else permissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }

    private fun startCamera() {
        controller = LifecycleCameraController(this)
        controller.setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.VIDEO_CAPTURE)
        controller.bindToLifecycle(this)
        preview.controller = controller
    }

    private fun ready() = ::controller.isInitialized && controller.initializationFuture.isDone
    private fun busy() = recording != null || countdown != null

    val filterNames get() = filters.map { it.first }

    fun cycleFlash() {
        if (!ready()) return
        flash = (flash + 1) % 3
        controller.imageCaptureFlashMode = listOf(
            ImageCapture.FLASH_MODE_OFF, ImageCapture.FLASH_MODE_ON, ImageCapture.FLASH_MODE_AUTO)[flash]
    }

    fun cycleTimer() {
        timer = when (timer) { 0 -> 3; 3 -> 10; else -> 0 }
    }

    /** 0 = layar penuh, 1 = 4:3, 2 = 16:9 */
    fun cycleRatio() {
        if (!ready() || busy()) return
        ratio = (ratio + 1) % 3
        preview.scaleType =
            if (ratio == 0) PreviewView.ScaleType.FILL_CENTER else PreviewView.ScaleType.FIT_CENTER
        val selector = ResolutionSelector.Builder().setAspectRatioStrategy(
            if (ratio == 2) AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
            else AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
        controller.previewResolutionSelector = selector
        controller.imageCaptureResolutionSelector = selector
    }

    fun zoom(z: Float) {
        if (!ready()) return
        val state = controller.zoomState.value ?: return
        controller.setZoomRatio(z.coerceIn(state.minZoomRatio, state.maxZoomRatio))
    }

    fun expose(p: Float) {
        exposure = p
        if (!ready()) return
        val e = controller.cameraInfo?.exposureState ?: return
        if (!e.isExposureCompensationSupported) return
        val r = e.exposureCompensationRange
        controller.cameraControl?.setExposureCompensationIndex((r.lower + (r.upper - r.lower) * p).toInt())
    }

    fun setVideo(video: Boolean) {
        if (busy()) return
        videoMode = video
        if (video) applyFilter(0)
    }

    fun applyFilter(i: Int) {
        filter = i
        val m = filters[i].second
        filterLayer.setLayerType(
            if (m == null) View.LAYER_TYPE_NONE else View.LAYER_TYPE_HARDWARE,
            m?.let { Paint().apply { colorFilter = ColorMatrixColorFilter(it) } })
    }

    fun flip() {
        if (!ready() || busy()) return
        front = !front
        controller.cameraSelector =
            if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
    }

    fun openGallery() {
        val uri = lastUri ?: return toast("Belum ada hasil")
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure { toast("Tidak ada aplikasi galeri") }
    }

    fun onShutter() {
        if (!ready() || countdown != null) return
        recording?.let { it.stop(); return }
        if (timer == 0) return capture()
        countdown = object : CountDownTimer(timer * 1000L, 1000L) {
            override fun onTick(left: Long) { status = "${(left + 999) / 1000}" }
            override fun onFinish() { countdown = null; status = ""; capture() }
        }.start()
    }

    private fun capture() {
        if (videoMode) return record()
        sound.play(MediaActionSound.SHUTTER_CLICK)
        photo()
    }

    private fun values(mime: String, dir: String) = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "AmbatuKamera_${System.currentTimeMillis()}")
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/AmbatuKamera")
    }

    private fun saved(uri: Uri?) {
        lastUri = uri
        if (uri != null) worker.execute {
            runCatching { contentResolver.loadThumbnail(uri, Size(200, 200), null) }
                .onSuccess { bmp -> runOnUiThread { thumbnail = bmp.asImageBitmap() } }
        }
        toast("Tersimpan di galeri")
    }

    private fun photo() {
        val matrix = filters[filter].second
        if (matrix == null) {
            val options = ImageCapture.OutputFileOptions.Builder(
                contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values("image/jpeg", "Pictures"))
                .setMetadata(ImageCapture.Metadata().apply { isReversedHorizontal = front && mirror })
                .build()
            controller.takePicture(options, mainExecutor, object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(r: ImageCapture.OutputFileResults) = saved(r.savedUri)
                override fun onError(e: ImageCaptureException) = toast("Gagal: ${e.message}").let {}
            })
        } else {
            controller.takePicture(worker, object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val uri = saveFiltered(image, matrix)
                        runOnUiThread { saved(uri) }
                    } catch (e: Exception) {
                        runOnUiThread { toast("Gagal: ${e.message}") }
                    } finally {
                        image.close()
                    }
                }
                override fun onError(e: ImageCaptureException) {
                    runOnUiThread { toast("Gagal: ${e.message}") }
                }
            })
        }
    }

    private fun saveFiltered(image: ImageProxy, matrix: ColorMatrix): Uri {
        val source = image.toBitmap()
        val turn = Matrix().apply {
            postRotate(image.imageInfo.rotationDegrees.toFloat())
            if (front && mirror) postScale(-1f, 1f)
        }
        val crop = image.cropRect
        val rotated = Bitmap.createBitmap(source, crop.left, crop.top, crop.width(), crop.height(), turn, true)
        val out = Bitmap.createBitmap(rotated.width, rotated.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(rotated, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) })
        val uri = contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values("image/jpeg", "Pictures"))
            ?: error("tidak bisa membuat file")
        contentResolver.openOutputStream(uri)!!.use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        return uri
    }

    private fun record() {
        val options = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values("video/mp4", "Movies")).build()
        val audio = if (granted(Manifest.permission.RECORD_AUDIO)) AudioConfig.create(true)
                    else AudioConfig.AUDIO_DISABLED
        var start = 0L
        recording = controller.startRecording(options, audio, mainExecutor) { event ->
            when (event) {
                is VideoRecordEvent.Start -> start = SystemClock.elapsedRealtime()
                is VideoRecordEvent.Status -> if (recording != null) {
                    val s = (SystemClock.elapsedRealtime() - start) / 1000
                    status = "● %02d:%02d".format(s / 60, s % 60)
                }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    status = ""
                    if (event.hasError()) toast("Video gagal (${event.error})")
                    else saved(event.outputResults.outputUri)
                }
            }
        }
    }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event.repeatCount == 0) onShutter()
            return true
        }
        return super.onKeyDown(code, event)
    }

    override fun onResume() {
        super.onResume()
        sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onPause() {
        sensors.unregisterListener(this)
        super.onPause()
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (level) tilt = Math.toDegrees(atan2(e.values[0].toDouble(), e.values[1].toDouble())).toFloat()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onDestroy() {
        countdown?.cancel()
        sound.release()
        worker.shutdown()
        super.onDestroy()
    }
}
