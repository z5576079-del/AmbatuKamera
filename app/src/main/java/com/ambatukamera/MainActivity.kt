package com.ambatukamera

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.CountDownTimer
import android.os.SystemClock
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.*
import androidx.activity.ComponentActivity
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
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private lateinit var controller: LifecycleCameraController
    private lateinit var preview: PreviewView
    private lateinit var filterLayer: FrameLayout
    private lateinit var grid: View
    private lateinit var shutter: View
    private lateinit var status: TextView
    private lateinit var zoomRow: LinearLayout
    private lateinit var filterRow: View
    private lateinit var exposure: SeekBar
    private val worker = Executors.newSingleThreadExecutor()
    private var recording: Recording? = null
    private var countdown: CountDownTimer? = null
    private var lastUri: Uri? = null
    private var videoMode = false
    private var front = false
    private var wide = false
    private var flash = 0
    private var timer = 0
    private var filter = 0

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
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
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

    /** Panel bergaya kaca: transparan, bergradasi, dengan tepi berkilau. */
    private fun glass(radius: Int, tint: Int = 0x33FFFFFF) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(0x66FFFFFF, tint, 0x22FFFFFF)
    ).apply {
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), 0x88FFFFFF.toInt())
    }

    private fun springy(v: View) = v.setOnTouchListener { view, e ->
        when (e.action) {
            MotionEvent.ACTION_DOWN -> view.animate().scaleX(.88f).scaleY(.88f).setDuration(90).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                view.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
        }
        false
    }

    private fun chip(label: String, action: (TextView) -> Unit) = TextView(this).apply {
        text = label
        setTextColor(Color.WHITE)
        textSize = 13f
        gravity = Gravity.CENTER
        background = glass(22)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { setMargins(dp(4), 0, dp(4), 0) }
        springy(this)
        setOnClickListener { if (ready()) action(this) }
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        gravity = Gravity.CENTER
        views.forEach { addView(it) }
    }

    private fun buildUi() {
        preview = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
        filterLayer = FrameLayout(this).apply { addView(preview, MATCH_PARENT, MATCH_PARENT) }
        grid = object : View(this) {
            private val p = Paint().apply { color = 0x66FFFFFF; strokeWidth = 2f }
            override fun onDraw(c: Canvas) {
                for (i in 1..2) {
                    c.drawLine(width * i / 3f, 0f, width * i / 3f, height.toFloat(), p)
                    c.drawLine(0f, height * i / 3f, width.toFloat(), height * i / 3f, p)
                }
            }
        }.apply { visibility = View.GONE }

        status = TextView(this).apply {
            setTextColor(0xFFFFD60A.toInt())
            textSize = 22f
            gravity = Gravity.CENTER
        }

        val top = row(
            chip("Flash: Off") { t ->
                flash = (flash + 1) % 3
                controller.imageCaptureFlashMode = listOf(
                    ImageCapture.FLASH_MODE_OFF, ImageCapture.FLASH_MODE_ON, ImageCapture.FLASH_MODE_AUTO)[flash]
                t.text = "Flash: " + listOf("Off", "On", "Auto")[flash]
            },
            chip("Timer: Off") { t ->
                timer = when (timer) { 0 -> 3; 3 -> 10; else -> 0 }
                t.text = if (timer == 0) "Timer: Off" else "Timer: ${timer}s"
            },
            chip("4:3") { t ->
                if (recording != null) return@chip
                wide = !wide
                val selector = ResolutionSelector.Builder().setAspectRatioStrategy(
                    if (wide) AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                    else AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
                controller.previewResolutionSelector = selector
                controller.imageCaptureResolutionSelector = selector
                t.text = if (wide) "16:9" else "4:3"
            },
            chip("Grid") { grid.visibility = if (grid.visibility == View.GONE) View.VISIBLE else View.GONE }
        )

        zoomRow = row(*listOf(0.5f, 1f, 2f, 5f).map { z ->
            chip(if (z < 1f) "0.5x" else "${z.toInt()}x") {
                val state = controller.zoomState.value ?: return@chip
                controller.setZoomRatio(z.coerceIn(state.minZoomRatio, state.maxZoomRatio))
            }
        }.toTypedArray())

        filterRow = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row(*filters.mapIndexed { i, f -> chip(f.first) { setFilter(i) } }.toTypedArray()))
        }

        exposure = SeekBar(this).apply {
            max = 100
            progress = 50
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) {
                    if (!user || !ready()) return
                    val e = controller.cameraInfo?.exposureState ?: return
                    if (!e.isExposureCompensationSupported) return
                    val r = e.exposureCompensationRange
                    controller.cameraControl?.setExposureCompensationIndex(r.lower + (r.upper - r.lower) * p / 100)
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }

        lateinit var photoChip: TextView
        lateinit var videoChip: TextView
        fun setMode(video: Boolean) {
            if (recording != null || countdown != null) return
            videoMode = video
            if (video) setFilter(0)
            filterRow.visibility = if (video) View.INVISIBLE else View.VISIBLE
            photoChip.alpha = if (video) .5f else 1f
            videoChip.alpha = if (video) 1f else .5f
            shutter.background = shutterShape()
        }
        photoChip = chip("FOTO") { setMode(false) }
        videoChip = chip("VIDEO") { setMode(true) }
        videoChip.alpha = .5f

        shutter = View(this).apply {
            background = shutterShape()
            springy(this)
            setOnClickListener { if (ready()) onShutter() }
        }
        val gallery = chip("Galeri") {
            val uri = lastUri ?: return@chip toast("Belum ada hasil")
            startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
        val flip = chip("Balik") {
            if (recording != null) return@chip
            front = !front
            controller.cameraSelector =
                if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        }
        val bottom = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(gallery)
            addView(shutter, LinearLayout.LayoutParams(dp(76), dp(76)).apply { setMargins(dp(40), 0, dp(40), 0) })
            addView(flip)
        }

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(12), dp(8), dp(20))
            background = glass(34, 0x22000000)
            listOf(zoomRow, exposure, filterRow, row(photoChip, videoChip), bottom).forEach {
                addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
            }
        }

        setContentView(FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(filterLayer, MATCH_PARENT, MATCH_PARENT)
            addView(grid, MATCH_PARENT, MATCH_PARENT)
            addView(top, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP).apply { topMargin = dp(12) })
            addView(status, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
            addView(controls, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply {
                setMargins(dp(8), 0, dp(8), dp(8))
            })
        })
    }

    private fun shutterShape() = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(if (recording != null) 0xFF8B0000.toInt() else if (videoMode) 0xFFFF3B30.toInt() else Color.WHITE)
        setStroke(dp(5), 0x99FFFFFF.toInt())
    }

    private fun setFilter(i: Int) {
        filter = i
        val m = filters[i].second
        filterLayer.setLayerType(
            if (m == null) View.LAYER_TYPE_NONE else View.LAYER_TYPE_HARDWARE,
            m?.let { Paint().apply { colorFilter = ColorMatrixColorFilter(it) } })
    }

    private fun onShutter() {
        if (countdown != null) return
        if (recording != null) { recording?.stop(); return }
        if (timer == 0) return capture()
        countdown = object : CountDownTimer(timer * 1000L, 1000L) {
            override fun onTick(left: Long) { status.text = "${(left + 999) / 1000}" }
            override fun onFinish() { countdown = null; status.text = ""; capture() }
        }.start()
    }

    private fun capture() = if (videoMode) record() else photo()

    private fun values(mime: String, dir: String) = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "AmbatuKamera_${System.currentTimeMillis()}")
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/AmbatuKamera")
    }

    private fun saved(uri: Uri?) {
        lastUri = uri
        toast("Tersimpan di galeri")
    }

    private fun photo() {
        val matrix = filters[filter].second
        if (matrix == null) {
            val options = ImageCapture.OutputFileOptions.Builder(
                contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values("image/jpeg", "Pictures")).build()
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
        val turn = Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
        val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, turn, true)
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
                    status.text = "● %02d:%02d".format(s / 60, s % 60)
                }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    status.text = ""
                    shutter.background = shutterShape()
                    if (event.hasError()) toast("Video gagal (${event.error})")
                    else saved(event.outputResults.outputUri)
                }
            }
        }
        shutter.background = shutterShape()
    }

    override fun onDestroy() {
        countdown?.cancel()
        worker.shutdown()
        super.onDestroy()
    }
}
