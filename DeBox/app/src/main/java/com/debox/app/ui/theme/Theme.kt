package com.debox.app.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.debox.app.R

// ---------- DeBox palette ----------
val Night = Color(0xFF0B0719)          // main background
val Aqua = Color(0xFF00F5D4)           // neon accent
val OnAqua = Color(0xFF0B0719)         // text on accent
val Card = Color(0xFF15102B)           // cards
val CardHigh = Color(0xFF1E1740)       // raised elements
val Stroke = Color(0xFF2D2556)         // outlines
val Muted = Color(0xFF9C95BF)          // secondary text
val Haze = Color(0xFF6B5BD6)           // violet highlight for gradients
val AquaSoft = Aqua.copy(alpha = 0.14f)
val Danger = Color(0xFFFF5C8A)
val SoundCloudOrange = Color(0xFFFF7A1A)
val YouTubeRed = Color(0xFFFF2D55)
val BandcampBlue = Color(0xFF4FA3D9)

val AquaGradient = Brush.linearGradient(listOf(Aqua, Color(0xFF3FA9FF), Haze))
val NightGlow = Brush.verticalGradient(listOf(Color(0xFF1A1240), Night))

// ---------- Fonts ----------
val Display = FontFamily(
    Font(R.font.unbounded_bold, FontWeight.Bold),
    Font(R.font.unbounded_extrabold, FontWeight.ExtraBold),
)
val Body = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal),
    Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_semibold, FontWeight.SemiBold),
    Font(R.font.manrope_bold, FontWeight.Bold),
    Font(R.font.manrope_extrabold, FontWeight.ExtraBold),
)

private val colors = darkColorScheme(
    primary = Aqua,
    onPrimary = OnAqua,
    primaryContainer = AquaSoft,
    onPrimaryContainer = Aqua,
    secondary = Haze,
    onSecondary = Color.White,
    tertiary = Aqua,
    background = Night,
    onBackground = Color.White,
    surface = Card,
    onSurface = Color.White,
    surfaceVariant = CardHigh,
    onSurfaceVariant = Muted,
    surfaceContainer = Card,
    surfaceContainerHigh = CardHigh,
    surfaceContainerHighest = Stroke,
    surfaceContainerLow = Card,
    secondaryContainer = CardHigh,
    onSecondaryContainer = Color.White,
    outline = Stroke,
    outlineVariant = Stroke,
    error = Danger,
)

private val typography = Typography(
    displaySmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 19.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 18.sp),
    titleMedium = TextStyle(fontFamily = Body, fontWeight = FontWeight.Bold, fontSize = 16.sp),
    titleSmall = TextStyle(fontFamily = Body, fontWeight = FontWeight.Bold, fontSize = 14.sp),
    bodyLarge = TextStyle(fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    bodyMedium = TextStyle(fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = 13.sp),
    bodySmall = TextStyle(fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = 12.sp),
    labelLarge = TextStyle(fontFamily = Body, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp),
    labelMedium = TextStyle(fontFamily = Body, fontWeight = FontWeight.Bold, fontSize = 12.sp),
    labelSmall = TextStyle(fontFamily = Body, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.2.sp),
)

@Composable
fun DeBoxTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography) {
        // Default colour for all text and icons: light on the dark background
        CompositionLocalProvider(
            LocalContentColor provides Color.White,
            LocalTextStyle provides MaterialTheme.typography.bodyLarge.copy(color = Color.White),
            content = content,
        )
    }
}
