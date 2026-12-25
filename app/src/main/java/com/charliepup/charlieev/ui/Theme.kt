package com.charliepup.charlieev.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.charliepup.charlieev.Palette
import com.charliepup.charlieev.R
import com.charliepup.charlieev.core.Level
import com.charliepup.charlieev.core.TileView

class Colors(val raw: Palette) {
    val ground = Color(raw.ground); val glow = Color(raw.glow); val card = Color(raw.card); val inner = Color(raw.inner); val cool = Color(raw.cool); val on = Color(raw.on); val line = Color(raw.line); val ink = Color(raw.ink); val muted = Color(raw.muted); val steel = Color(raw.steel)
    val off = Color(raw.off); val regen = Color(raw.regen); val draw = Color(raw.draw); val alert = Color(raw.alert)
    fun of(v: TileView) = when { v.stale || v.value == "–" -> muted; v.level == Level.ALERT -> alert; v.level == Level.WATCH -> draw; else -> ink }
}

val LocalColors = staticCompositionLocalOf { Colors(Palette.night) }
val colors: Colors @Composable get() = LocalColors.current

val Figtree = FontFamily(Font(R.font.figtree_medium, FontWeight.Medium), Font(R.font.figtree_bold, FontWeight.Bold))
fun figure(size: Int) = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = (size * 1.1).sp, fontFeatureSettings = "tnum")
private val type = Typography().run {
    fun TextStyle.f() = copy(fontFamily = Figtree, fontWeight = FontWeight.Medium, letterSpacing = 0.sp)
    copy(bodyLarge = bodyLarge.f(), bodyMedium = bodyMedium.f(), bodySmall = bodySmall.f(), labelLarge = labelLarge.f(), labelMedium = labelMedium.f(), titleLarge = titleLarge.f(), titleMedium = titleMedium.f(), headlineSmall = headlineSmall.f())
}

@Composable fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val c = remember(dark) { Colors(if (dark) Palette.night else Palette.day) }
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(primary = c.steel, onPrimary = c.on, background = c.ground, onBackground = c.ink, surface = c.ground, onSurface = c.ink,
        surfaceVariant = c.off, onSurfaceVariant = c.muted, outline = c.muted, outlineVariant = c.line, error = c.alert, secondaryContainer = c.off, onSecondaryContainer = c.ink,
        surfaceContainer = c.card, surfaceContainerHigh = c.card, surfaceContainerHighest = c.off, surfaceContainerLow = c.card)
    CompositionLocalProvider(LocalColors provides c) { MaterialTheme(colorScheme = scheme, typography = type) { ProvideTextStyle(type.bodyLarge, content) } }
}
