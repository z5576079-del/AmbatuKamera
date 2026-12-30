package com.ambatukamera

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin

private val Accent = Color(0xFFFFD60A)

/** Kaca cair: blur dan pembiasan dari gambar kamera di belakangnya. */
private fun Modifier.glass(a: MainActivity, backdrop: Backdrop, radius: Dp, extra: Float = 0f) =
    drawBackdrop(
        backdrop = backdrop,
        shape = { RoundedCornerShape(radius) },
        effects = {
            vibrancy()
            blur(a.glassBlur.dp.toPx())
            lens(14.dp.toPx(), a.glassLens.dp.toPx())
        },
        onDrawSurface = { drawRect(Color.Black.copy(alpha = (a.glassShade + extra).coerceAtMost(0.85f))) }
    )

/** Tombol yang membal saat ditekan. */
@Composable
private fun Springy(modifier: Modifier, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 1.12f else 1f, spring(dampingRatio = 0.45f), label = "press")
    Box(
        Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(modifier)
            .clickable(source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}

@Composable
private fun Label(text: String, color: Color = Color.White, size: Int = 13) =
    BasicText(text, style = TextStyle(color = color, fontSize = size.sp, fontWeight = FontWeight.SemiBold))

@Composable
private fun Chip(a: MainActivity, backdrop: Backdrop, text: String, active: Boolean = false, onClick: () -> Unit) =
    Springy(Modifier.glass(a, backdrop, 20.dp).height(40.dp), onClick) {
        Box(Modifier.padding(horizontal = 14.dp)) { Label(text, if (active) Accent else Color.White) }
    }

@Composable
fun CameraScreen(a: MainActivity) {
    val backdrop = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color.Black)) {
            AndroidView(factory = { a.filterLayer }, modifier = Modifier.fillMaxSize())
        }

        if (a.grid) Canvas(Modifier.fillMaxSize()) {
            for (i in 1..2) {
                val x = size.width * i / 3
                val y = size.height * i / 3
                drawLine(Color.White.copy(alpha = 0.4f), Offset(x, 0f), Offset(x, size.height), 2f)
                drawLine(Color.White.copy(alpha = 0.4f), Offset(0f, y), Offset(size.width, y), 2f)
            }
        }
        if (a.level) Box(
            Modifier.align(Alignment.Center).width(160.dp).height(2.dp)
                .graphicsLayer { rotationZ = a.tilt }
                .background(if (abs(a.tilt) < 1f) Accent else Color.White.copy(alpha = 0.8f))
        )

        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(10.dp)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Chip(a, backdrop, "Atur", a.settingsOpen) { a.settingsOpen = !a.settingsOpen }
                if (a.lensCount > 1) Chip(a, backdrop, "Lensa") { a.nextLens() }
                Chip(a, backdrop, "Flash " + listOf("Off", "On", "Auto")[a.flash], a.flash != 0) { a.cycleFlash() }
                Chip(a, backdrop, if (a.timer == 0) "Timer" else "${a.timer}s", a.timer != 0) { a.cycleTimer() }
                Chip(a, backdrop, listOf("Penuh", "4:3", "16:9")[a.ratio]) { a.cycleRatio() }
                Chip(a, backdrop, "Grid", a.grid) { a.grid = !a.grid }
                Chip(a, backdrop, "Level", a.level) { a.level = !a.level }
                Chip(a, backdrop, "Cermin", a.mirror) { a.mirror = !a.mirror; a.saveSettings() }
            }

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (a.status.isNotEmpty()) Box(
                    Modifier.glass(a, backdrop, 28.dp).padding(horizontal = 24.dp, vertical = 14.dp)
                ) { Label(a.status, Accent, 28) }
            }

            Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(0.6f, 1f, 2f, 5f).forEach { step ->
                    val z = if (step < 1f) a.minZoom else step
                    if ((step >= 1f || a.minZoom < 1f) && z <= a.maxZoom) {
                        Springy(Modifier.glass(a, backdrop, 20.dp).size(40.dp), { a.zoom(z) }) {
                            Label(times(z), if (abs(a.zoomRatio - z) < 0.05f) Accent else Color.White, 12)
                        }
                    }
                }
            }
            ZoomDial(a)
            Spacer(Modifier.height(10.dp))

            Column(
                Modifier.fillMaxWidth().glass(a, backdrop, 36.dp, 0.12f).padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Geser untuk mengatur pencahayaan
                Canvas(Modifier.fillMaxWidth().height(24.dp).pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        a.expose((change.position.x / size.width).coerceIn(0f, 1f))
                    }
                }) {
                    val y = size.height / 2
                    drawLine(Color.White.copy(alpha = 0.4f), Offset(0f, y), Offset(size.width, y), 4f)
                    drawCircle(Accent, 9.dp.toPx(), Offset(size.width * a.exposure, y))
                }
                if (a.mode == Mode.FOTO) Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    a.filterNames.forEachIndexed { i, name ->
                        Box(Modifier.clickable { a.applyFilter(i) }.padding(6.dp)) {
                            Label(name, if (i == a.filter) Accent else Color.White)
                        }
                    }
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Mode.values().forEach { m ->
                        Box(Modifier.clickable { a.chooseMode(m) }.padding(6.dp)) {
                            Label(m.label, if (a.mode == m) Accent else Color.White)
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Springy(Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.15f)), { a.openGallery() }) {
                        val thumb = a.thumbnail
                        if (thumb != null) Image(thumb, "Galeri", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else Label("Galeri", size = 11)
                    }
                    Springy(Modifier.size(80.dp).border(4.dp, Color.White.copy(alpha = 0.8f), CircleShape).padding(9.dp), { a.onShutter() }) {
                        val inner = if (a.recording != null) RoundedCornerShape(8.dp) else CircleShape
                        Box(
                            Modifier.fillMaxSize().padding(if (a.recording != null) 12.dp else 0.dp)
                                .background(if (a.videoMode) Color(0xFFFF3B30) else Color.White, inner)
                        )
                    }
                    Springy(Modifier.glass(a, backdrop, 28.dp).size(56.dp), { a.flip() }) { Label("Balik", size = 11) }
                }
            }
        }
    
        if (a.settingsOpen) Column(
            Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 70.dp, start = 16.dp, end = 16.dp)
                .fillMaxWidth().heightIn(max = 430.dp)
                .glass(a, backdrop, 30.dp, 0.1f)
                .verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Label("LIQUID GLASS (berubah langsung)", Accent)
            Setting("Keburaman", a.glassBlur, 0f..24f) { a.glassBlur = it; a.saveSettings() }
            Setting("Pembiasan", a.glassLens, 0f..60f) { a.glassLens = it; a.saveSettings() }
            Setting("Kegelapan", a.glassShade, 0f..0.6f) { a.glassShade = it; a.saveSettings() }
            Label("KAMERA", Accent)
            Toggle("Stabilisasi", a.stabilize) { a.updateCamera { a.stabilize = !a.stabilize } }
            if (a.stabilizerInfo.isNotEmpty()) Label(a.stabilizerInfo, Color.White.copy(alpha = 0.7f), 11)
            Toggle("Foto kualitas maksimum", a.maxQuality) { a.updateCamera { a.maxQuality = !a.maxQuality } }
            Toggle("Video 4K", a.uhd) { a.updateCamera { a.uhd = !a.uhd } }
            Toggle("60 fps (jika didukung)", a.fps60) { a.updateCamera { a.fps60 = !a.fps60 } }
            Toggle("Suara shutter", a.shutterSound) { a.shutterSound = !a.shutterSound; a.saveSettings() }
        }
    }
}

private fun times(z: Float) =
    if (abs(z - z.toInt()) < 0.05f) "${z.toInt()}x" else String.format(Locale.US, "%.1fx", z)

@Composable
private fun Toggle(name: String, on: Boolean, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween) {
        Label(name)
        Label(if (on) "AKTIF" else "MATI", if (on) Accent else Color.White.copy(alpha = 0.6f))
    }

@Composable
private fun Setting(name: String, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit) {
    Label(name)
    Canvas(Modifier.fillMaxWidth().height(26.dp).pointerInput(Unit) {
        detectHorizontalDragGestures { event, _ ->
            val p = (event.position.x / size.width).coerceIn(0f, 1f)
            change(range.start + (range.endInclusive - range.start) * p)
        }
    }) {
        val y = size.height / 2
        val x = size.width * (value - range.start) / (range.endInclusive - range.start)
        drawLine(Color.White.copy(alpha = 0.35f), Offset(0f, y), Offset(size.width, y), 8f)
        drawLine(Accent, Offset(0f, y), Offset(x, y), 8f)
        drawCircle(Color.White, 10.dp.toPx(), Offset(x, y))
    }
}

/** Roda zoom melengkung: geser ke kiri untuk memperbesar. */
@Composable
private fun ZoomDial(a: MainActivity) {
    val measurer = rememberTextMeasurer()
    Canvas(Modifier.fillMaxWidth().height(62.dp).pointerInput(Unit) {
        detectHorizontalDragGestures { _, dx -> a.dragZoom(exp(-dx * 0.004f)) }
    }) {
        val radius = size.width * 0.85f
        val center = Offset(size.width / 2, radius + 8.dp.toPx())
        fun point(angle: Float, r: Float) = Offset(center.x + r * sin(angle), center.y - r * cos(angle))
        val now = ln(a.zoomRatio)
        val from = ln(a.minZoom)
        val to = ln(a.maxZoom)
        var v = from
        while (v <= to + 0.001f) {
            val angle = (v - now) * 0.42f
            if (abs(angle) < 0.6f) drawLine(
                Color.White.copy(alpha = 1f - abs(angle) / 0.65f), point(angle, radius), point(angle, radius - 8.dp.toPx()), 3f)
            v += 0.08f
        }
        listOf(a.minZoom, 1f, 2f, 5f, 10f).distinct().filter { it >= a.minZoom && it <= a.maxZoom }.forEach {
            val angle = (ln(it) - now) * 0.42f
            if (abs(angle) < 0.55f && abs(angle) > 0.09f) {
                val text = measurer.measure(times(it), TextStyle(color = Color.White, fontSize = 11.sp))
                val at = point(angle, radius - 22.dp.toPx())
                drawText(text, topLeft = Offset(at.x - text.size.width / 2, at.y - text.size.height / 2))
            }
        }
        drawLine(Accent, point(0f, radius + 6.dp.toPx()), point(0f, radius - 12.dp.toPx()), 6f)
        val value = measurer.measure(times(a.zoomRatio), TextStyle(color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold))
        drawText(value, topLeft = Offset(center.x - value.size.width / 2, 24.dp.toPx()))
    }
}
