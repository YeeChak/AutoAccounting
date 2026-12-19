package net.ankio.auto.service.ocr

internal data class OcrFrame(val top: Int, val sourceHeight: Int, val width: Int, val height: Int)

// 保留先裁剪再缩放的取整方式，实际像素只绘制一次。
internal fun ocrFrame(width: Int, height: Int, statusBar: Int): OcrFrame {
    val top = statusBar.takeIf { it in 1 until height } ?: 0
    val remaining = height - top
    val scale = minOf(1f, 720f / minOf(width, remaining))
    return OcrFrame(top, remaining, (width * scale).toInt(), (remaining * scale).toInt())
}
