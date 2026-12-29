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
import kotlin.math.abs

private val Accent = Color(0xFFFFD60A)

/** Kaca cair: blur dan pembiasan dari gambar kamera di belakangnya. */
private fun Modifier.glass(backdrop: Backdrop, radius: Dp, tint: Color = Color.Black.copy(alpha = 0.18f)) =
    drawBackdrop(
        backdrop = backdrop,
        shape = { RoundedCornerShape(radius) },
        effects = {
            vibrancy()
            blur(3.dp.toPx())
            lens(14.dp.toPx(), 28.dp.toPx())
        },
        onDrawSurface = { drawRect(tint) }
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
private fun Chip(backdrop: Backdrop, text: String, active: Boolean = false, onClick: () -> Unit) =
    Springy(Modifier.glass(backdrop, 20.dp).height(40.dp), onClick) {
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
                Chip(backdrop, "Flash " + listOf("Off", "On", "Auto")[a.flash], a.flash != 0) { a.cycleFlash() }
                Chip(backdrop, if (a.timer == 0) "Timer" else "${a.timer}s", a.timer != 0) { a.cycleTimer() }
                Chip(backdrop, listOf("Penuh", "4:3", "16:9")[a.ratio]) { a.cycleRatio() }
                Chip(backdrop, "Grid", a.grid) { a.grid = !a.grid }
                Chip(backdrop, "Level", a.level) { a.level = !a.level }
                Chip(backdrop, "Cermin", a.mirror) { a.mirror = !a.mirror }
            }

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (a.status.isNotEmpty()) Box(
                    Modifier.glass(backdrop, 28.dp).padding(horizontal = 24.dp, vertical = 14.dp)
                ) { Label(a.status, Accent, 28) }
            }

            Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("0.5x" to 0.5f, "1x" to 1f, "2x" to 2f, "5x" to 5f).forEach { (name, z) ->
                    Springy(Modifier.glass(backdrop, 22.dp).size(44.dp), { a.zoom(z) }) { Label(name, size = 12) }
                }
            }
            Spacer(Modifier.height(10.dp))

            Column(
                Modifier.fillMaxWidth().glass(backdrop, 36.dp, Color.Black.copy(alpha = 0.3f)).padding(14.dp),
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
                if (!a.videoMode) Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    a.filterNames.forEachIndexed { i, name ->
                        Box(Modifier.clickable { a.applyFilter(i) }.padding(6.dp)) {
                            Label(name, if (i == a.filter) Accent else Color.White)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Box(Modifier.clickable { a.setVideo(false) }.padding(6.dp)) {
                        Label("FOTO", if (a.videoMode) Color.White else Accent)
                    }
                    Box(Modifier.clickable { a.setVideo(true) }.padding(6.dp)) {
                        Label("VIDEO", if (a.videoMode) Accent else Color.White)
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
                    Springy(Modifier.glass(backdrop, 28.dp).size(56.dp), { a.flip() }) { Label("Balik", size = 11) }
                }
            }
        }
    }
}
