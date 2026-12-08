package com.zuraruldev.mikusongstracker.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Dark Miku-teal palette extracted from MikuRay's Material 3 Expressive night theme.
 */
object MikuColors {
    val Background = Color(0xFF0E1513)
    val Card = Color(0xFF161D1C)
    val CardElevated = Color(0xFF1A2120)
    val ChipSurface = Color(0xFF252B2A)
    val SecondaryContainer = Color(0xFF334B47)
    val Primary = Color(0xFF82D5C8)
    val BrandTeal = Color(0xFF39C5BB)
    val OnPrimary = Color(0xFF003731)
    val PrimaryContainer = Color(0xFF005048)
    val OnPrimaryContainer = Color(0xFF9EF2E4)
    val OnSurface = Color(0xFFDDE4E1)
    val OnSurfaceVariant = Color(0xFFBEC9C6)
    val Outline = Color(0xFF899390)
    val AccentCoral = Color(0xFFE58C8A)
    val AccentMint = Color(0xFF7FD192)
    val Warning = Color(0xFFFFB74D)
    val Error = Color(0xFFFFB4AB)
}

private val MikuDarkColorScheme = darkColorScheme(
    primary = MikuColors.Primary,
    onPrimary = MikuColors.OnPrimary,
    primaryContainer = MikuColors.PrimaryContainer,
    onPrimaryContainer = MikuColors.OnPrimaryContainer,
    secondary = Color(0xFFB1CCC6),
    onSecondary = Color(0xFF1C3531),
    secondaryContainer = MikuColors.SecondaryContainer,
    onSecondaryContainer = Color(0xFFCCE8E2),
    tertiary = Color(0xFFADCAE6),
    onTertiary = Color(0xFF153349),
    tertiaryContainer = Color(0xFF2D4961),
    onTertiaryContainer = Color(0xFFCCE5FF),
    background = MikuColors.Background,
    onBackground = MikuColors.OnSurface,
    surface = MikuColors.Background,
    onSurface = MikuColors.OnSurface,
    surfaceVariant = MikuColors.CardElevated,
    onSurfaceVariant = MikuColors.OnSurfaceVariant,
    surfaceContainerLowest = MikuColors.Background,
    surfaceContainerLow = MikuColors.Card,
    surfaceContainer = MikuColors.CardElevated,
    surfaceContainerHigh = MikuColors.ChipSurface,
    surfaceContainerHighest = MikuColors.SecondaryContainer,
    outline = MikuColors.Outline,
    outlineVariant = Color(0xFF3F4947),
    error = MikuColors.Error,
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val MikuShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
)

private val MikuTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
    ),
    titleLarge = TextStyle(
        fontSize = 21.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    ),
)

/**
 * Applies MikuSongsTracker's dark Miku-teal Material 3 theme.
 */
@Composable
fun MikuSongsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MikuDarkColorScheme,
        shapes = MikuShapes,
        typography = MikuTypography,
        content = content,
    )
}

/**
 * Returns a time-of-day greeting subtitle for the framed Miku banner card.
 */
fun timeGreetingForHour(hourOfDay: Int): String {
    val normalizedHour = ((hourOfDay % 24) + 24) % 24
    return when (normalizedHour) {
        in 5..11 -> "Beautiful morning for a song!"
        in 12..16 -> "Beautiful day for a song!"
        in 17..20 -> "Evening soundtrack time!"
        else -> "Late-night listening?"
    }
}

/**
 * MikuRay-inspired playful banner taglines rotated on app launch.
 */
val MikuBannerTaglines: List<String> = listOf(
    "Beautiful day for a song!",
    "Focus! Ready, go!",
    "Miku-Miku ni shite ageru!",
    "Let's do our best! 39!",
    "Welcome back, Master!",
    "Let the music in..!",
    "Reach the highest note!",
    "Writing lyrics for me?",
)

fun mikuBannerTagline(index: Int): String {
    val safeIdx = ((index % MikuBannerTaglines.size) + MikuBannerTaglines.size) % MikuBannerTaglines.size
    return MikuBannerTaglines[safeIdx]
}
