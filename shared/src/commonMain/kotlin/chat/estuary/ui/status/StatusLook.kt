package chat.estuary.ui.status

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle

/**
 * How a text status looks: WhatsApp's font numbers (its `FontType`: 0 system, 1 system text, 2
 * script, 6 bold, 7 "Morning Breeze", 8 "Calistoga", 9 "Exo 2" extra bold, 10 "Courier Prime"
 * bold) drawn with the closest families every platform has.
 */
fun statusTextStyle(font: Int?): TextStyle = when (font) {
    2, 7 -> TextStyle(fontFamily = FontFamily.Cursive, fontStyle = FontStyle.Italic)
    6 -> TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold)
    8 -> TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
    9 -> TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.ExtraBold)
    10 -> TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
    else -> TextStyle(fontFamily = FontFamily.SansSerif)
}

/** The fonts the composer goes through, in turn. */
val STATUS_FONTS = listOf(0, 8, 10, 2, 9)

/** The backgrounds the composer goes through, in turn (0xAARRGGBB, as WhatsApp sends them). */
val STATUS_BACKGROUNDS: List<Long> = listOf(
    0xFF1F7A63, // teal
    0xFF5C6BC0, // indigo
    0xFF7E57C2, // violet
    0xFFC2185B, // raspberry
    0xFFB26A00, // amber
    0xFF2E7D32, // green
    0xFF37474F, // slate
    0xFF6D4C41, // cocoa
)

/** A text status's background ([argb] as sent; a calm slate when it has none). */
fun statusBackground(argb: UInt?): Color = Color(argb?.toLong() ?: STATUS_BACKGROUNDS[6])
