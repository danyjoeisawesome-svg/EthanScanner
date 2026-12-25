package com.ethanscanner.app.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import com.ethanscanner.app.R

/**
 * The look: the blue billing-counter screens Indian hospitals and chemists ran for years.
 * One typeface, sixteen-colour palette, double-ruled boxes, grey bars, hard shadows.
 * It is a screen, so it is the same in light and dark mode.
 */
object Crt {
    val Blue = Color(0xFF0000A0)     // the screen
    val Deep = Color(0xFF000058)     // where you type
    val White = Color(0xFFFFFFFF)
    val Dim = Color(0xFFB9C0FF)      // secondary text
    val Yellow = Color(0xFFFFFF55)   // money, and the main key
    val Cyan = Color(0xFF55FFFF)     // labels, and anything selected
    val Grey = Color(0xFFC0C0C0)     // bars and pop-ups
    val Black = Color(0xFF000000)
    val Red = Color(0xFFAA0000)      // needs attention
}

val Terminal = FontFamily(Font(R.font.terminal))

object Type {
    val body = TextStyle(fontFamily = Terminal, fontSize = 21.sp, lineHeight = 23.sp)
    val small = TextStyle(fontFamily = Terminal, fontSize = 18.sp, lineHeight = 20.sp)
    val big = TextStyle(fontFamily = Terminal, fontSize = 46.sp, lineHeight = 46.sp)
}

@Composable
fun EthanTheme(content: @Composable () -> Unit) = CompositionLocalProvider(
    LocalTextStyle provides Type.body, LocalContentColor provides Crt.White,
    LocalTextSelectionColors provides TextSelectionColors(Crt.Yellow, Crt.Cyan.copy(alpha = .4f)),
    content = content,
)
