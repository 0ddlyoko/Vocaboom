package me.oddlyoko.vocaboom.client.screen

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import kotlin.math.max

/** Colours of the Vocaboom manager and language setup screens. */
internal object Palette {
    const val BG = 0xFF070A12.toInt()
    const val SURFACE = 0xFF101726.toInt()
    const val SURFACE_2 = 0xFF151F32.toInt()
    const val BORDER = 0xFF2A3852.toInt()
    const val PURPLE = 0xFFA285FF.toInt()
    const val CYAN = 0xFF49DDD3.toInt()
    const val GREEN = 0xFF5CE69A.toInt()
    const val RED = 0xFFFF687F.toInt()
    const val WHITE = 0xFFEEF3FF.toInt()
    const val MUTED = 0xFF8996AF.toInt()
}

internal fun inside(mx: Double, my: Double, x: Int, y: Int, w: Int, h: Int): Boolean =
    mx >= x && mx < x + w && my >= y && my < y + h

/** A screen area, computed once and used both to draw it and to hit-test clicks on it. */
internal data class Rect(val x: Int, val y: Int, val w: Int, val h: Int) {
    fun contains(mx: Double, my: Double): Boolean = inside(mx, my, x, y, w, h)
}

/** A filled box with a one-pixel [border]. */
internal fun panel(context: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, fill: Int, border: Int) {
    if (w > 1 && h > 1) {
        context.fill(x, y, x + w, y + h, border)
        context.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill)
    }
}

/** [text] cut to [maxWidth] pixels with an ellipsis; empty when there is no room for more than the ellipsis. */
internal fun Font.trimToWidth(text: String, maxWidth: Int): String = when {
    maxWidth <= 8 -> ""
    width(text) <= maxWidth -> text
    else -> "${plainSubstrByWidth(text, max(1, maxWidth - 8))}…"
}
