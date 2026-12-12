package app.vdvoem.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance

private const val MIN_CONTENT_CONTRAST = 4.5f

/** Preserves the preferred tint or emphasis whenever it remains readable on its container. */
fun readableContentColor(background: Color, preferred: Color, fallback: Color): Color =
    if (contentContrast(preferred, background) >= MIN_CONTENT_CONTRAST) preferred else fallback

internal fun contentContrast(foreground: Color, background: Color): Float {
    val opaqueBackground = background.compositeOver(Color.White)
    val foregroundLuminance = foreground.compositeOver(opaqueBackground).luminance()
    val backgroundLuminance = opaqueBackground.luminance()
    return (maxOf(foregroundLuminance, backgroundLuminance) + 0.05f) /
        (minOf(foregroundLuminance, backgroundLuminance) + 0.05f)
}

/** Максимальный контраст чёрного или белого с уже скомпонованным непрозрачным фоном. */
fun contrastingContentColor(background: Color): Color {
    require(background.alpha == 1f) { "Фон должен быть непрозрачным: сначала наложите его на подложку." }
    return if (contentContrast(Color.Black, background) >= contentContrast(Color.White, background)) {
        Color.Black
    } else {
        Color.White
    }
}

/** Подбирает читаемый текст, сохраняя исходный оттенок при достаточном контрасте. */
fun automaticContainerContent(background: Color, preferred: Color): Color =
    readableContentColor(
        background = background,
        preferred = preferred,
        fallback = contrastingContentColor(background.compositeOver(Color.White))
    )
