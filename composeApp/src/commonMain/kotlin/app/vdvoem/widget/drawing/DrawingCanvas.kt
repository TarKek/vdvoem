package app.vdvoem.widget.drawing

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.vdvoem.core.ui.theme.VdvoemSizes
import kotlin.math.roundToInt

private fun Line.path() = Path().also { path ->
    trace(path::moveTo, path::quadraticTo, path::lineTo)
}

private fun DrawScope.paint(line: Line, paper: Int, path: Path) {
    val color = Color(line.color(paper))
    val width = widths[line.width]
    if (line.points.size == 1) {
        val dot = line.points.first()
        drawCircle(color, width / 2f, Offset(dot.x.toFloat(), dot.y.toFloat()))
    } else {
        drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
internal fun DrawingCanvas(
    image: Drawing, description: String, paint: Int = 0, width: Int = 1,
    onEdit: ((Drawing) -> Unit)? = null
) {
    val paths = remember(image.lines) { image.lines.map { it.path() } }
    val preview = remember(image, paint, width) { mutableStateOf<Line?>(null, neverEqualPolicy()) }
    val edit by rememberUpdatedState(onEdit)
    val input = if (onEdit == null || image.full || paint == ERASER && !image.hasInk) Modifier else
        Modifier.pointerInput(image, paint, width) {
            val capacity = minOf(GRID, MAX_POINTS - image.pointCount)
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val points = mutableListOf<Dot>()
                fun append(position: Offset) {
                    if (!position.x.isFinite() || !position.y.isFinite() || points.size == capacity) return
                    fun coord(value: Float) = (value * GRID / size.width.coerceAtLeast(1)).roundToInt().coerceIn(0, GRID)
                    val dot = Dot(coord(position.x), coord(position.y))
                    val last = points.lastOrNull()
                    if (last != null) {
                        val dx = dot.x - last.x
                        val dy = dot.y - last.y
                        if (dx * dx + dy * dy < 64) return
                    }
                    points.add(dot)
                    preview.value = Line(paint, width, points)
                }
                try {
                    append(down.position)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        change.consume()
                        append(change.position)
                        if (!change.pressed || points.size == capacity) {
                            preview.value?.let { edit?.invoke(image.copy(lines = image.lines + it.copy(points = points.toList()))) }
                            break
                        }
                    }
                } finally {
                    preview.value = null
                }
            }
        }
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).clipToBounds()
        .border(VdvoemSizes.borderThin, MaterialTheme.colorScheme.outline)
        .semantics { contentDescription = description }.then(input)) {
        drawRect(Color(papers[image.paper]))
        scale(size.width / GRID, pivot = Offset.Zero) {
            image.lines.forEachIndexed { i, line -> paint(line, image.paper, paths[i]) }
            preview.value?.let { paint(it, image.paper, it.path()) }
        }
    }
}
