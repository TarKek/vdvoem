package app.vdvoem.widget.drawing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

internal fun drawingSide(size: Int) = size.coerceIn(0, 640)

fun renderDrawing(payload: String, size: Int): Bitmap? {
    val side = drawingSide(size)
    if (side == 0) return null
    val drawing = decodeDrawing(payload) ?: return null
    val image = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(image)
    canvas.drawColor(papers[drawing.paper])
    val scale = side.toFloat() / GRID
    canvas.scale(scale, scale)
    val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    val path = Path()
    for (line in drawing.lines) {
        brush.color = line.color(drawing.paper)
        brush.strokeWidth = widths[line.width]
        if (line.points.size == 1) {
            val dot = line.points.first()
            brush.style = Paint.Style.FILL
            canvas.drawCircle(dot.x.toFloat(), dot.y.toFloat(), brush.strokeWidth / 2f, brush)
        } else {
            brush.style = Paint.Style.STROKE
            path.rewind()
            line.trace(path::moveTo, path::quadTo, path::lineTo)
            canvas.drawPath(path, brush)
        }
    }
    return image
}
