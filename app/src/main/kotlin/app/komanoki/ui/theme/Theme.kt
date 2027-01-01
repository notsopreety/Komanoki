package app.komanoki.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import app.komanoki.R
import app.komanoki.data.AppSettings
import app.komanoki.data.Palette
import app.komanoki.data.ThemeMode
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme

val LocalDark = staticCompositionLocalOf { false }
val LocalSettings = staticCompositionLocalOf { AppSettings() }

val supportsWallpaperColor = Build.VERSION.SDK_INT >= 31

/** Seeds offered when wallpaper colour is off (or on Android 11 and older). */
val SeedChoices = listOf(0xFFB3532F, 0xFFC62828, 0xFFB5305A, 0xFF9C3FA8, 0xFF7A4FC0, 0xFF3F5FBF, 0xFF0B6FB8, 0xFF00707E, 0xFF00796B, 0xFF3D7A3A, 0xFF6B7A12, 0xFF8A6A00, 0xFF6D4C41, 0xFF546E7A)
    .map { it.toInt() }

@Composable
fun KomanokiTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val black = dark && settings.pureBlack
    val scheme = remember(dark, black, settings.dynamicColor, settings.seed, settings.palette, configuration) {
        if (settings.dynamicColor && Build.VERSION.SDK_INT >= 31) {
            val wallpaper = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            if (black) wallpaper.copy(background = Color.Black, surface = Color.Black) else wallpaper
        } else {
            seeded(settings.seed, dark, black, settings.palette)
        }
    }
    CompositionLocalProvider(LocalDark provides dark, LocalSettings provides settings) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = MotionScheme.expressive(),
            typography = AppTypography,
            content = content,
        )
    }
}

/** Re-themes a title's screens from its cover. Falls through while the colour is unknown. */
@Composable
fun CoverTheme(seed: Int?, content: @Composable () -> Unit) {
    val settings = LocalSettings.current
    val dark = LocalDark.current
    val base = MaterialTheme.colorScheme
    val scheme = remember(seed, dark, settings.pureBlack, settings.coverColors, settings.palette, base) {
        if (seed == null || !settings.coverColors) base else seeded(seed, dark, dark && settings.pureBlack, settings.palette)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

private fun seeded(seed: Int, dark: Boolean, black: Boolean, palette: Palette): ColorScheme =
    dynamicColorScheme(
        seedColor = Color(seed), isDark = dark, isAmoled = black,
        style = when (palette) {
            Palette.Calm -> PaletteStyle.TonalSpot
            Palette.Vivid -> PaletteStyle.Vibrant
            Palette.Playful -> PaletteStyle.Expressive
            Palette.Rainbow -> PaletteStyle.Rainbow
            Palette.Fruit -> PaletteStyle.FruitSalad
            Palette.True -> PaletteStyle.Fidelity
            Palette.Muted -> PaletteStyle.Neutral
            Palette.Grey -> PaletteStyle.Monochrome
        },
    )

@OptIn(ExperimentalTextApi::class)
private val Flex = FontFamily(
    listOf(400, 500, 600, 700, 800).map {
        Font(
            R.font.google_sans_flex,
            weight = FontWeight(it),
            variationSettings = FontVariation.Settings(FontVariation.weight(it)),
        )
    },
)

private fun TextStyle.flex(weight: Int? = null) =
    copy(fontFamily = Flex, fontWeight = weight?.let(::FontWeight) ?: fontWeight)

private val AppTypography = Typography().run {
    copy(
        displayLarge = displayLarge.flex(),
        displayMedium = displayMedium.flex(),
        displaySmall = displaySmall.flex(),
        headlineLarge = headlineLarge.flex(),
        headlineMedium = headlineMedium.flex(),
        headlineSmall = headlineSmall.flex(),
        titleLarge = titleLarge.flex(),
        titleMedium = titleMedium.flex(),
        titleSmall = titleSmall.flex(),
        bodyLarge = bodyLarge.flex(),
        bodyMedium = bodyMedium.flex(),
        bodySmall = bodySmall.flex(),
        labelLarge = labelLarge.flex(),
        labelMedium = labelMedium.flex(),
        labelSmall = labelSmall.flex(),
        displayLargeEmphasized = displayLargeEmphasized.flex(800),
        displayMediumEmphasized = displayMediumEmphasized.flex(800),
        displaySmallEmphasized = displaySmallEmphasized.flex(800),
        headlineLargeEmphasized = headlineLargeEmphasized.flex(800),
        headlineMediumEmphasized = headlineMediumEmphasized.flex(700),
        headlineSmallEmphasized = headlineSmallEmphasized.flex(700),
        titleLargeEmphasized = titleLargeEmphasized.flex(700),
        titleMediumEmphasized = titleMediumEmphasized.flex(700),
        titleSmallEmphasized = titleSmallEmphasized.flex(700),
        bodyLargeEmphasized = bodyLargeEmphasized.flex(),
        bodyMediumEmphasized = bodyMediumEmphasized.flex(),
        bodySmallEmphasized = bodySmallEmphasized.flex(),
        labelLargeEmphasized = labelLargeEmphasized.flex(700),
        labelMediumEmphasized = labelMediumEmphasized.flex(700),
        labelSmallEmphasized = labelSmallEmphasized.flex(700),
    )
}
