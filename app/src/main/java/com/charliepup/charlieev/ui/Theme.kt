package com.charliepup.charlieev.ui

import android.graphics.Typeface
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.charliepup.charlieev.Palette
import com.charliepup.charlieev.core.Level
import com.charliepup.charlieev.core.TileView

class Colors(val raw: Palette) {
    val ground = Color(raw.ground); val line = Color(raw.line); val ink = Color(raw.ink); val muted = Color(raw.muted); val steel = Color(raw.steel)
    val off = Color(raw.off); val regen = Color(raw.regen); val draw = Color(raw.draw); val alert = Color(raw.alert)
    fun of(v: TileView) = when { v.stale || v.value == "–" -> muted; v.level == Level.ALERT -> alert; v.level == Level.WATCH -> draw; else -> ink }
}

val LocalColors = staticCompositionLocalOf { Colors(Palette.night) }
val colors: Colors @Composable get() = LocalColors.current

val Figures = FontFamily(Typeface.create("sans-serif-condensed", Typeface.BOLD))
fun figure(size: Int) = TextStyle(fontFamily = Figures, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = (size * 1.05).sp)

@Composable fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val c = remember(dark) { Colors(if (dark) Palette.night else Palette.day) }
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(primary = c.steel, onPrimary = c.ground, background = c.ground, onBackground = c.ink, surface = c.ground, onSurface = c.ink,
        surfaceVariant = c.off, onSurfaceVariant = c.muted, outline = c.muted, outlineVariant = c.line, error = c.alert, secondaryContainer = c.off, onSecondaryContainer = c.ink,
        surfaceContainer = c.ground, surfaceContainerHigh = c.ground, surfaceContainerHighest = c.off, surfaceContainerLow = c.ground)
    CompositionLocalProvider(LocalColors provides c) { MaterialTheme(colorScheme = scheme, content = content) }
}
