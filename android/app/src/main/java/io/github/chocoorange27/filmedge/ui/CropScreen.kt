package io.github.chocoorange27.filmedge.ui

import android.graphics.Matrix
import android.graphics.Paint as AndroidPaint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.dp
import io.github.chocoorange27.filmedge.core.CropBox
import io.github.chocoorange27.filmedge.core.CropMath
import io.github.chocoorange27.filmedge.core.Scene
import io.github.chocoorange27.filmedge.ui.theme.FilmEdgeColors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The full-screen composition editor.
 *
 * Every gesture moves only the draft: no native render happens until
 * [StudioViewModel.applyCrop] commits it.
 */
@Composable
fun CropScreen(state: StudioUiState, viewModel: StudioViewModel) {
    val draft = state.cropDraft ?: return
    val scene = state.scene ?: return
    val bitmap = state.originalBitmap
    val retained = CropMath.retained(scene, draft.settings)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FilmEdgeColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconAction(onClick = { viewModel.cancelCrop() }) {
                Icon(Icons.Default.Close, contentDescription = "取消", Modifier.size(20.dp))
            }
            Text(
                "构图裁切",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 6.dp),
            )
            Spacer(Modifier.weight(1f))
            InfoPill("保留 ${(retained * 100).toInt()}%")
            Spacer(Modifier.width(4.dp))
            IconAction(onClick = { viewModel.toggleCropThirds() }) {
                Icon(
                    Icons.Default.GridOn,
                    contentDescription = "三分线",
                    Modifier.size(18.dp),
                    tint = if (draft.showThirds) FilmEdgeColors.Accent else FilmEdgeColors.TextSecondary,
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(FilmEdgeColors.Bg),
            contentAlignment = Alignment.Center,
        ) {
            CropCanvas(state, scene, draft, bitmap, viewModel)
        }

        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            StudioSlider(
                label = "缩放",
                value = draft.settings.zoom.toFloat(),
                range = 1f..3f,
                valueText = "%.2f×".format(draft.settings.zoom),
                onStart = { viewModel.beginCropGesture() },
                onValueChange = { viewModel.setCropZoom(it.toDouble()) },
                onStop = { },
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                StudioButton(
                    text = "撤回",
                    onClick = { viewModel.undoCrop() },
                    enabled = draft.canUndo,
                    modifier = Modifier.weight(1f),
                )
                StudioButton(
                    text = "重置",
                    onClick = { viewModel.resetCrop() },
                    modifier = Modifier.weight(1f),
                )
                StudioButton(
                    text = "取消",
                    onClick = { viewModel.cancelCrop() },
                    modifier = Modifier.weight(1f),
                )
                StudioButton(
                    text = "应用构图",
                    onClick = { viewModel.applyCrop() },
                    kind = StudioButtonKind.Primary,
                    modifier = Modifier.weight(1.4f),
                )
            }
        }
    }
}

/**
 * The composition canvas. [Scene] coordinates are millimetres in the upright
 * photo's space; the canvas maps them to pixels once per layout and every
 * gesture converts back through the same scale.
 */
@Composable
private fun CropCanvas(
    state: StudioUiState,
    scene: Scene,
    draft: StudioStateLogic.CropDraft,
    bitmap: android.graphics.Bitmap?,
    viewModel: StudioViewModel,
) {
    var canvasSize by remember { mutableStateOf(Size.Zero) }
    // The canvas shows the whole film surface, so the photo, the gate and the
    // gesture scale all share one millimetres-to-pixels factor.
    val scale = if (canvasSize.width > 0f && canvasSize.height > 0f) {
        min(canvasSize.width / scene.widthMM.toFloat(), canvasSize.height / scene.heightMM.toFloat())
    } else {
        0f
    }
    val originX = (canvasSize.width - scene.widthMM.toFloat() * scale) / 2f
    val originY = (canvasSize.height - scene.heightMM.toFloat() * scale) / 2f

    val bitmapPaint = remember { AndroidPaint(AndroidPaint.FILTER_BITMAP_FLAG or AndroidPaint.ANTI_ALIAS_FLAG) }
    val polyMatrix = remember { Matrix() }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(scene, scale, originX, originY) {
                if (scale <= 0f) return@pointerInput
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var gestureUndoRecorded = false
                    var pastSlop = false
                    var zoomAccum = 1f
                    var panAccum = Offset.Zero
                    do {
                        val event = awaitPointerEvent()
                        val canceled = event.changes.any { it.isConsumed }
                        if (!canceled) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            if (!pastSlop) {
                                zoomAccum *= zoomChange
                                panAccum += panChange
                                val centroidSize = event.calculateCentroidSize(useCurrent = false)
                                val zoomMotion = abs(1f - zoomAccum) * centroidSize
                                if (zoomMotion > touchSlop || panAccum.getDistance() > touchSlop) {
                                    pastSlop = true
                                }
                            }
                            if (pastSlop && (zoomChange != 1f || panChange != Offset.Zero)) {
                                if (!gestureUndoRecorded) {
                                    viewModel.beginCropGesture()
                                    gestureUndoRecorded = true
                                }
                                if (panChange != Offset.Zero) {
                                    // CropMath.pan divides dx/dy by pixelsPerMM itself.
                                    viewModel.panCrop(
                                        panChange.x.toDouble(),
                                        panChange.y.toDouble(),
                                        scale.toDouble(),
                                    )
                                }
                                if (zoomChange != 1f) {
                                    val liveZoom = viewModel.state.value.cropDraft?.settings?.zoom ?: 1.0
                                    val centroid = event.calculateCentroid(useCurrent = false)
                                    val point = if (centroid != Offset.Unspecified) {
                                        listOf(
                                            ((centroid.x - originX) / scale).toDouble(),
                                            ((centroid.y - originY) / scale).toDouble(),
                                        )
                                    } else {
                                        null
                                    }
                                    viewModel.zoomCrop(liveZoom * zoomChange.toDouble(), point)
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (!canceled && event.changes.any { it.pressed })
                }
            },
    ) {
        canvasSize = size
        if (scale <= 0f) return@Canvas

        val box = CropMath.box(scene, draft.settings)
        val a = scene.photoLinear[0].toFloat()
        val b = scene.photoLinear[1].toFloat()
        val c = scene.photoLinear[2].toFloat()
        val d = scene.photoLinear[3].toFloat()
        val tx = scene.photoCenter[0].toFloat()
        val ty = scene.photoCenter[1].toFloat()

        // The photo, mapped exactly by the scene's affine and the draft's crop box.
        if (bitmap != null && !bitmap.isRecycled) {
            drawPhotoQuad(
                bitmap = bitmap,
                box = box,
                scene = scene,
                scale = scale,
                originX = originX,
                originY = originY,
                matrix = polyMatrix,
                paint = bitmapPaint,
            )
        }

        // Transform the upright gate corners through photoLinear so rotated frames
        // (90° / 270°) show the exact oriented gate aperture.
        val halfW = scene.gateWidth.toFloat() / 2f
        val halfH = scene.gateHeight.toFloat() / 2f
        val gateXs = floatArrayOf(
            originX + (a * -halfW + c * -halfH + tx) * scale,
            originX + (a * halfW + c * -halfH + tx) * scale,
            originX + (a * halfW + c * halfH + tx) * scale,
            originX + (a * -halfW + c * halfH + tx) * scale,
        )
        val gateYs = floatArrayOf(
            originY + (b * -halfW + d * -halfH + ty) * scale,
            originY + (b * halfW + d * -halfH + ty) * scale,
            originY + (b * halfW + d * halfH + ty) * scale,
            originY + (b * -halfW + d * halfH + ty) * scale,
        )
        val gateLeft = gateXs.min().coerceIn(0f, size.width)
        val gateRight = gateXs.max().coerceIn(0f, size.width)
        val gateTop = gateYs.min().coerceIn(0f, size.height)
        val gateBottom = gateYs.max().coerceIn(0f, size.height)
        val gateSize = Size(max(0f, gateRight - gateLeft), max(0f, gateBottom - gateTop))

        // Dim only the four regions outside the gate so the photo inside stays crisp.
        val scrim = Color.Black.copy(alpha = 0.62f)
        if (gateTop > 0f) {
            drawRect(color = scrim, topLeft = Offset.Zero, size = Size(size.width, gateTop))
        }
        if (gateBottom < size.height) {
            drawRect(color = scrim, topLeft = Offset(0f, gateBottom), size = Size(size.width, size.height - gateBottom))
        }
        if (gateLeft > 0f && gateSize.height > 0f) {
            drawRect(color = scrim, topLeft = Offset(0f, gateTop), size = Size(gateLeft, gateSize.height))
        }
        if (gateRight < size.width && gateSize.height > 0f) {
            drawRect(
                color = scrim,
                topLeft = Offset(gateRight, gateTop),
                size = Size(size.width - gateRight, gateSize.height),
            )
        }

        drawRect(
            color = FilmEdgeColors.Accent,
            topLeft = Offset(gateLeft, gateTop),
            size = gateSize,
            style = Stroke(width = 2f),
        )
        if (draft.showThirds) {
            val thirdW = gateSize.width / 3f
            val thirdH = gateSize.height / 3f
            for (i in 1..2) {
                drawLine(
                    color = Color.White.copy(alpha = 0.5f),
                    start = Offset(gateLeft + thirdW * i, gateTop),
                    end = Offset(gateLeft + thirdW * i, gateTop + gateSize.height),
                    strokeWidth = 1f,
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.5f),
                    start = Offset(gateLeft, gateTop + thirdH * i),
                    end = Offset(gateLeft + gateSize.width, gateTop + thirdH * i),
                    strokeWidth = 1f,
                )
            }
        }
    }
}

/**
 * Maps the source bitmap's four corners onto the scene's affine-transformed crop
 * box via `Matrix.setPolyToPoly`, preserving exact rotation, pan and zoom with
 * hardware-accelerated bilinear filtering.
 */
private fun DrawScope.drawPhotoQuad(
    bitmap: android.graphics.Bitmap,
    box: CropBox,
    scene: Scene,
    scale: Float,
    originX: Float,
    originY: Float,
    matrix: Matrix,
    paint: AndroidPaint,
) {
    val a = scene.photoLinear[0].toFloat()
    val b = scene.photoLinear[1].toFloat()
    val c = scene.photoLinear[2].toFloat()
    val d = scene.photoLinear[3].toFloat()
    val tx = scene.photoCenter[0].toFloat()
    val ty = scene.photoCenter[1].toFloat()
    val x0 = box.x.toFloat()
    val y0 = box.y.toFloat()
    val x1 = (box.x + box.width).toFloat()
    val y1 = (box.y + box.height).toFloat()

    val w = bitmap.width.toFloat()
    val h = bitmap.height.toFloat()
    val src = floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h)
    val dst = floatArrayOf(
        originX + (a * x0 + c * y0 + tx) * scale,
        originY + (b * x0 + d * y0 + ty) * scale,
        originX + (a * x1 + c * y0 + tx) * scale,
        originY + (b * x1 + d * y0 + ty) * scale,
        originX + (a * x1 + c * y1 + tx) * scale,
        originY + (b * x1 + d * y1 + ty) * scale,
        originX + (a * x0 + c * y1 + tx) * scale,
        originY + (b * x0 + d * y1 + ty) * scale,
    )
    matrix.reset()
    if (matrix.setPolyToPoly(src, 0, dst, 0, 4)) {
        drawContext.canvas.nativeCanvas.drawBitmap(bitmap, matrix, paint)
    }
}
