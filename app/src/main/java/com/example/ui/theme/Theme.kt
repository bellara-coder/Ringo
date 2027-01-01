package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.ringo.core.i18n.AppLanguage
import com.example.ringo.core.i18n.AppStrings
import com.example.ringo.core.i18n.LocalAppStrings

private val RingoDarkColorScheme = darkColorScheme(
    primary = RingoViolet,
    onPrimary = Color.White,
    primaryContainer = VioletContainerDark,
    onPrimaryContainer = RingoVioletSoft,
    secondary = RingoCoral,
    onSecondary = Color.White,
    secondaryContainer = CoralContainerDark,
    onSecondaryContainer = SoftCoral,
    tertiary = ElectricTeal,
    onTertiary = DeepSpaceNavy,
    tertiaryContainer = TealContainerDark,
    onTertiaryContainer = TealContainerLight,
    background = DeepSpaceNavy,
    onBackground = IceWhite,
    surface = SurfaceNavy,
    onSurface = IceWhite,
    surfaceVariant = CardNavy,
    onSurfaceVariant = MutedSlate,
    surfaceContainerLow = Color(0xFF12152A),
    surfaceContainer = SurfaceNavy,
    surfaceContainerHigh = CardNavy,
    surfaceContainerHighest = ElevatedNavyCard,
    error = CrimsonAlert,
    onError = Color.White,
    errorContainer = Color(0xFF5A161F),
    onErrorContainer = Color(0xFFFFD6DC),
    outline = Color(0xFF2E355C)
)

private val RingoLightColorScheme = lightColorScheme(
    primary = Color(0xFF6443F5),
    onPrimary = Color.White,
    primaryContainer = VioletContainerLight,
    onPrimaryContainer = Color(0xFF26127A),
    secondary = Color(0xFFE54D67),
    onSecondary = Color.White,
    secondaryContainer = CoralContainerLight,
    onSecondaryContainer = Color(0xFF6E0E22),
    tertiary = DeepTeal,
    onTertiary = Color.White,
    tertiaryContainer = TealContainerLight,
    onTertiaryContainer = Color(0xFF002922),
    background = PorcelainLight,
    onBackground = InkDark,
    surface = CardLight,
    onSurface = InkDark,
    surfaceVariant = SoftLavenderTint,
    onSurfaceVariant = MutedInkLight,
    surfaceContainerLow = Color(0xFFF3F4FB),
    surfaceContainer = SoftLavenderTint,
    surfaceContainerHigh = Color(0xFFE7E9F6),
    surfaceContainerHighest = Color(0xFFDCDFF0),
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = Color(0xFFFFE5E8),
    onErrorContainer = Color(0xFF6E0E17),
    outline = Color(0xFFD0D4E6)
)

val RingoShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

val RingoBrandGradient = Brush.linearGradient(listOf(RingoViolet, RingoCoral))

enum class ThemePreference { SYSTEM, DARK, LIGHT }

@Composable
fun RingoTheme(
    themePreference: ThemePreference = ThemePreference.DARK,
    dynamicColor: Boolean = false,
    appLanguage: AppLanguage = AppLanguage.ENGLISH,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> RingoDarkColorScheme
        else -> RingoLightColorScheme
    }

    val strings = AppStrings.forLanguage(appLanguage)
    val layoutDirection = if (appLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(
        LocalAppStrings provides strings,
        LocalLayoutDirection provides layoutDirection
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ringoTypography(preferMalayalam = appLanguage == AppLanguage.MALAYALAM),
            shapes = RingoShapes,
            content = content
        )
    }
}
