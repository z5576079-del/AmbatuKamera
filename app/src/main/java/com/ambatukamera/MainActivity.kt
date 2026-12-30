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
import android.animation.ValueAnimator
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.util.Range
import android.view.animation.DecelerateInterpolator
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.exp
import kotlin.math.ln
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
    var mode by mutableStateOf(Mode.FOTO)
    val videoMode get() = mode == Mode.VIDEO || mode == Mode.SINEMATIK
    var zoomRatio by mutableFloatStateOf(1f)
    var minZoom by mutableFloatStateOf(1f)
    var maxZoom by mutableFloatStateOf(1f)
    var lensCount by mutableIntStateOf(1)
    var settingsOpen by mutableStateOf(false)
    var glassBlur by mutableFloatStateOf(4f)
    var glassLens by mutableFloatStateOf(28f)
    var glassShade by mutableFloatStateOf(0.18f)
    var stabilize by mutableStateOf(true)
    var maxQuality by mutableStateOf(true)
    var uhd by mutableStateOf(false)
    var fps60 by mutableStateOf(false)
    var shutterSound by mutableStateOf(true)
    var stabilizerInfo by mutableStateOf("")
    private var lens = 0
    private var cameraId = ""
    private var zoomAnimator: ValueAnimator? = null
    private var provider: ProcessCameraProvider? = null
    private var extensions: ExtensionsManager? = null
    private var buffer: Recording? = null
    private var bufferStart = 0L
    private var bufferFile: File? = null
    private var shotAt = 0L
    private var shotFile: File? = null
    private var resumed = false
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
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
        loadSettings()
        preview = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        filterLayer = FrameLayout(this).apply { addView(preview, MATCH_PARENT, MATCH_PARENT) }
        setContent { CameraScreen(this) }
        if (granted(Manifest.permission.CAMERA)) startCamera()
        else permissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }

    private fun startCamera() {
        controller = LifecycleCameraController(this)
        applyUseCases()
        applyQuality()
        controller.bindToLifecycle(this)
        preview.controller = controller
        controller.zoomState.observe(this) {
            zoomRatio = it.zoomRatio
            minZoom = it.minZoomRatio
            maxZoom = it.maxZoomRatio
            val info = controller.cameraInfo ?: return@observe
            val id = Camera2CameraInfo.from(info).cameraId
            if (id != cameraId) {
                cameraId = id
                applyTuning()
            }
        }
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val p = future.get()
            provider = p
            lensCount = lensIds().size
            val ext = ExtensionsManager.getInstanceAsync(this, p)
            ext.addListener({ extensions = ext.get() }, mainExecutor)
        }, mainExecutor)
    }

    private fun applyUseCases() {
        val photoOnly = mode == Mode.MALAM || mode == Mode.HDR || mode == Mode.POTRET
        controller.setEnabledUseCases(
            if (photoOnly) CameraController.IMAGE_CAPTURE
            else CameraController.IMAGE_CAPTURE or CameraController.VIDEO_CAPTURE)
    }

    private fun applyQuality() {
        controller.imageCaptureMode =
            if (maxQuality) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
            else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
        val size = ResolutionSelector.Builder().setAspectRatioStrategy(
            if (ratio == 2) AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
            else AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        controller.previewResolutionSelector = size.build()
        if (maxQuality) size.setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
        controller.imageCaptureResolutionSelector = size.build()
        val quality = if (uhd) Quality.UHD else Quality.FHD
        controller.videoCaptureQualitySelector =
            QualitySelector.from(quality, FallbackStrategy.higherQualityOrLowerThan(quality))
    }

    /** Stabilisasi, fps, pengurangan noise, ketajaman, dan bokeh sinematik. */
    private fun applyTuning() {
        val control = controller.cameraControl ?: return
        val info = Camera2CameraInfo.from(controller.cameraInfo ?: return)
        val options = CaptureRequestOptions.Builder()

        val eis = info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
            ?: intArrayOf()
        val ois = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
            ?: intArrayOf()
        val hasOis = ois.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
        var electronic = 0
        if (stabilize) {
            electronic = when {
                Build.VERSION.SDK_INT >= 33 && eis.contains(2) -> 2 // pratinjau + video
                eis.contains(1) -> 1
                else -> 0
            }
            if (hasOis) options.setCaptureRequestOption(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
        }
        options.setCaptureRequestOption(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, electronic)
        stabilizerInfo = when {
            !stabilize -> "Stabilisasi mati"
            hasOis && electronic != 0 -> "HP ini: OIS + elektronik aktif"
            hasOis -> "HP ini: OIS aktif"
            electronic != 0 -> "HP ini: stabilisasi elektronik aktif"
            else -> "Lensa ini tidak mendukung stabilisasi"
        }

        val rates = info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
        if (fps60 && rates?.any { it.upper == 60 } == true) options.setCaptureRequestOption(
            CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, rates.filter { it.upper == 60 }.maxByOrNull { it.lower }
                ?: Range(60, 60))

        if (mode == Mode.SINEMATIK && hasBokeh(info)) {
            options.setCaptureRequestOption(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_USE_EXTENDED_SCENE_MODE)
            options.setCaptureRequestOption(
                CaptureRequest.CONTROL_EXTENDED_SCENE_MODE, CameraMetadata.CONTROL_EXTENDED_SCENE_MODE_BOKEH_CONTINUOUS)
        }
        Camera2CameraControl.from(control).setCaptureRequestOptions(options.build())
    }

    private fun hasBokeh(info: Camera2CameraInfo) = Build.VERSION.SDK_INT >= 30 &&
        info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AVAILABLE_EXTENDED_SCENE_MODE_CAPABILITIES)
            ?.any { it.mode == CameraMetadata.CONTROL_EXTENDED_SCENE_MODE_BOKEH_CONTINUOUS } == true

    private fun facing() = if (front) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK

    private fun lensIds(): List<String> = provider?.availableCameraInfos
        ?.filter { it.lensFacing == facing() }
        ?.map { Camera2CameraInfo.from(it).cameraId } ?: emptyList()

    private fun selector(): CameraSelector {
        val id = lensIds().getOrNull(lens)
        val builder = CameraSelector.Builder().requireLensFacing(facing())
        if (lens != 0 && id != null) builder.addCameraFilter { list ->
            list.filter { Camera2CameraInfo.from(it).cameraId == id }
        }
        return builder.build()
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
        stopBuffer()
        ratio = (ratio + 1) % 3
        preview.scaleType =
            if (ratio == 0) PreviewView.ScaleType.FILL_CENTER else PreviewView.ScaleType.FIT_CENTER
        applyQuality()
        restartBufferSoon()
    }

    /** Zoom beranimasi dalam skala logaritmik agar terasa halus. */
    fun zoom(z: Float) {
        if (!ready()) return
        val target = z.coerceIn(minZoom, maxZoom)
        zoomAnimator?.cancel()
        zoomAnimator = ValueAnimator.ofFloat(ln(zoomRatio), ln(target)).apply {
            duration = 450
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { controller.setZoomRatio(exp(it.animatedValue as Float).coerceIn(minZoom, maxZoom)) }
            start()
        }
    }

    fun dragZoom(factor: Float) {
        if (!ready()) return
        zoomAnimator?.cancel()
        zoomRatio = (zoomRatio * factor).coerceIn(minZoom, maxZoom)
        controller.setZoomRatio(zoomRatio)
    }

    fun nextLens() {
        if (!ready() || busy()) return
        val ids = lensIds()
        if (ids.size < 2) return toast("HP ini hanya membuka satu lensa; pakai zoom untuk berpindah")
        stopBuffer()
        lens = (lens + 1) % ids.size
        runCatching { controller.cameraSelector = selector() }.onFailure { toast("Lensa tidak bisa dipakai") }
        toast("Lensa ${lens + 1} dari ${ids.size}")
        restartBufferSoon()
    }

    fun expose(p: Float) {
        exposure = p
        if (!ready()) return
        val e = controller.cameraInfo?.exposureState ?: return
        if (!e.isExposureCompensationSupported) return
        val r = e.exposureCompensationRange
        controller.cameraControl?.setExposureCompensationIndex((r.lower + (r.upper - r.lower) * p).toInt())
    }

    fun chooseMode(next: Mode) {
        if (!ready() || busy() || next == mode) return
        val base = selector()
        val extension = when (next) {
            Mode.MALAM -> ExtensionMode.NIGHT
            Mode.HDR -> ExtensionMode.HDR
            Mode.POTRET -> ExtensionMode.BOKEH
            else -> null
        }
        val manager = extensions
        if (extension != null && (manager == null || !manager.isExtensionAvailable(base, extension)))
            return toast("HP ini tidak menyediakan mode ${next.label} untuk aplikasi lain")
        if (next == Mode.SINEMATIK && controller.cameraInfo?.let { hasBokeh(Camera2CameraInfo.from(it)) } != true)
            return toast("HP ini tidak mendukung blur video dari kamera")
        stopBuffer()
        mode = next
        if (next != Mode.FOTO) applyFilter(0)
        applyUseCases()
        controller.cameraSelector =
            if (extension != null) manager!!.getExtensionEnabledCameraSelector(base, extension) else base
        applyTuning()
        restartBufferSoon()
    }

    fun updateCamera(change: () -> Unit) {
        change()
        saveSettings()
        if (!ready() || busy()) return
        stopBuffer()
        applyQuality()
        applyTuning()
        restartBufferSoon()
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
        stopBuffer()
        if (mode == Mode.MALAM || mode == Mode.HDR || mode == Mode.POTRET) {
            mode = Mode.FOTO
            applyUseCases()
        }
        front = !front
        lens = 0
        runCatching { controller.cameraSelector = selector() }.onFailure {
            front = !front
            toast("Kamera tidak tersedia")
        }
        lensCount = lensIds().size
        restartBufferSoon()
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
        if (shutterSound) sound.play(MediaActionSound.SHUTTER_CLICK)
        if (mode == Mode.LIVE) liveShot() else photo()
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

    // ---- Foto Live: rekam terus ke cache, ambil 1,5 detik sebelum dan sesudah jepretan ----
    private fun restartBufferSoon() {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ startBuffer() }, 700)
    }

    private fun startBuffer() {
        if (!resumed || mode != Mode.LIVE || buffer != null || recording != null || !ready()) return
        val file = File(cacheDir, "live_${System.currentTimeMillis()}.mp4")
        val audio = if (granted(Manifest.permission.RECORD_AUDIO)) AudioConfig.create(true)
                    else AudioConfig.AUDIO_DISABLED
        runCatching {
            var started: Recording? = null
            started = controller.startRecording(FileOutputOptions.Builder(file).build(), audio, mainExecutor) { event ->
                if (event is VideoRecordEvent.Start) bufferStart = SystemClock.elapsedRealtime()
                if (event is VideoRecordEvent.Finalize) {
                    if (buffer === started) buffer = null
                    finishLive(file)
                    restartBufferSoon()
                }
            }
            bufferFile = file
            bufferStart = SystemClock.elapsedRealtime()
            buffer = started
            // putar ulang buffer agar file tidak membesar
            handler.postDelayed({ if (shotFile == null) stopBuffer() }, 15_000)
        }.onFailure { toast("Foto Live tidak bisa merekam di HP ini") }
    }

    private fun stopBuffer() {
        buffer?.stop()
        buffer = null
    }

    private fun liveShot() {
        if (buffer == null) return toast("Live belum siap, coba lagi sebentar")
        if (shotFile != null) return
        val jpeg = File(cacheDir, "shot.jpg")
        jpeg.delete()
        shotFile = jpeg
        shotAt = SystemClock.elapsedRealtime()
        status = "LIVE"
        val options = ImageCapture.OutputFileOptions.Builder(jpeg)
            .setMetadata(ImageCapture.Metadata().apply { isReversedHorizontal = front && mirror }).build()
        controller.takePicture(options, mainExecutor, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                handler.postDelayed({ stopBuffer() }, (shotAt + 1500 - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            }
            override fun onError(e: ImageCaptureException) {
                shotFile = null
                status = ""
                toast("Gagal: ${e.message}")
            }
        })
    }

    private fun finishLive(video: File) {
        val jpeg = shotFile
        if (jpeg == null || !jpeg.exists() || video != bufferFile) {
            video.delete()
            return
        }
        shotFile = null
        status = ""
        val startUs = (shotAt - bufferStart - 1500).coerceAtLeast(0) * 1000
        worker.execute {
            val clip = File(cacheDir, "clip.mp4")
            runCatching {
                LivePhoto.trim(video, clip, startUs)
                val values = values("image/jpeg", "Pictures")
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, "AmbatuKamera_${System.currentTimeMillis()}.MP.jpg")
                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("tidak bisa membuat file")
                contentResolver.openOutputStream(uri)!!.use { LivePhoto.write(jpeg, clip, it) }
                runOnUiThread { saved(uri) }
            }.onFailure { e -> runOnUiThread { toast("Foto Live gagal: ${e.message}") } }
            video.delete()
            clip.delete()
            jpeg.delete()
        }
    }

    // ---- Pengaturan tersimpan ----
    private fun store() = getSharedPreferences("settings", MODE_PRIVATE)

    private fun loadSettings() = store().run {
        glassBlur = getFloat("blur", 4f)
        glassLens = getFloat("lens", 28f)
        glassShade = getFloat("shade", 0.18f)
        stabilize = getBoolean("stabilize", true)
        maxQuality = getBoolean("quality", true)
        uhd = getBoolean("uhd", false)
        fps60 = getBoolean("fps60", false)
        shutterSound = getBoolean("sound", true)
        mirror = getBoolean("mirror", true)
    }

    fun saveSettings() = store().edit()
        .putFloat("blur", glassBlur).putFloat("lens", glassLens).putFloat("shade", glassShade)
        .putBoolean("stabilize", stabilize).putBoolean("quality", maxQuality).putBoolean("uhd", uhd)
        .putBoolean("fps60", fps60).putBoolean("sound", shutterSound).putBoolean("mirror", mirror)
        .apply()

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event.repeatCount == 0) onShutter()
            return true
        }
        return super.onKeyDown(code, event)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        restartBufferSoon()
        sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onPause() {
        sensors.unregisterListener(this)
        resumed = false
        handler.removeCallbacksAndMessages(null)
        stopBuffer()
        saveSettings()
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

enum class Mode(val label: String) {
    SINEMATIK("SINEMATIK"), VIDEO("VIDEO"), FOTO("FOTO"), LIVE("LIVE"),
    POTRET("POTRET"), MALAM("MALAM"), HDR("HDR")
}
