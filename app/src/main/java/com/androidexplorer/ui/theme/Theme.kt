package com.androidexplorer.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.androidexplorer.data.Accent
import com.androidexplorer.data.ThemeMode

val LocalDarkTheme = staticCompositionLocalOf { false }

/** Odtenek in nasičenost barvnega poudarka; iz njiju izpeljemo celotno shemo. */
private fun Accent.hue(): Pair<Float, Float> = when (this) {
    Accent.BLUE, Accent.DYNAMIC -> 218f to 0.78f
    Accent.TEAL -> 184f to 0.72f
    Accent.GREEN -> 150f to 0.55f
    Accent.VIOLET -> 262f to 0.60f
    Accent.ORANGE -> 20f to 0.80f
    Accent.GRAPHITE -> 215f to 0.14f
}

/** Barva poudarka za prikaz v nastavitvah. */
fun Accent.swatch(): Color = hue().let { (h, s) -> Color.hsl(h, s, 0.42f) }

private fun scheme(accent: Accent, dark: Boolean, amoled: Boolean): ColorScheme {
    val (h, s) = accent.hue()
    fun a(l: Float, k: Float = 1f) = Color.hsl(h, s * k, l)
    /** Nevtralne ploskve z rahlim pridihom poudarka. */
    fun n(l: Float, k: Float = 0.10f) = Color.hsl(h, k.coerceAtMost(s), l)
    val side = Color.hsl((h + 28f) % 360f, s * 0.45f, if (dark) 0.74f else 0.36f)
    return if (dark) {
        fun surface(l: Float) = n(if (amoled) (l - 0.07f).coerceAtLeast(0f) else l, 0.14f)
        darkColorScheme(
            primary = a(0.74f), onPrimary = a(0.14f), primaryContainer = a(0.24f, 0.70f), onPrimaryContainer = a(0.90f),
            inversePrimary = a(0.40f),
            secondary = side, onSecondary = n(0.12f), secondaryContainer = n(0.24f, 0.22f), onSecondaryContainer = n(0.90f),
            tertiary = Color.hsl(38f, 0.75f, 0.68f), onTertiary = Color.hsl(38f, 0.6f, 0.12f),
            tertiaryContainer = Color.hsl(38f, 0.45f, 0.22f), onTertiaryContainer = Color.hsl(38f, 0.75f, 0.88f),
            background = surface(0.07f), onBackground = n(0.92f), surface = surface(0.07f), onSurface = n(0.92f),
            surfaceVariant = surface(0.18f), onSurfaceVariant = n(0.70f), surfaceTint = a(0.74f),
            surfaceBright = surface(0.22f), surfaceDim = surface(0.07f),
            surfaceContainerLowest = surface(0.07f), surfaceContainerLow = surface(0.11f), surfaceContainer = surface(0.13f),
            surfaceContainerHigh = surface(0.16f), surfaceContainerHighest = surface(0.20f),
            inverseSurface = n(0.90f), inverseOnSurface = n(0.12f),
            outline = n(0.50f), outlineVariant = n(0.24f),
            error = Color(0xFFFF8A80), onError = Color(0xFF4A0905), errorContainer = Color(0xFF5C1712), onErrorContainer = Color(0xFFFFDAD6),
        )
    } else lightColorScheme(
        primary = a(0.40f), onPrimary = Color.White, primaryContainer = a(0.92f), onPrimaryContainer = a(0.20f),
        inversePrimary = a(0.78f),
        secondary = side, onSecondary = Color.White, secondaryContainer = n(0.91f, 0.40f), onSecondaryContainer = n(0.20f, 0.30f),
        tertiary = Color.hsl(32f, 0.85f, 0.33f), onTertiary = Color.White,
        tertiaryContainer = Color.hsl(38f, 0.90f, 0.90f), onTertiaryContainer = Color.hsl(32f, 0.80f, 0.18f),
        background = n(0.965f, 0.25f), onBackground = n(0.11f, 0.20f), surface = n(0.965f, 0.25f), onSurface = n(0.11f, 0.20f),
        surfaceVariant = n(0.92f, 0.20f), onSurfaceVariant = n(0.38f, 0.12f), surfaceTint = a(0.40f),
        surfaceBright = Color.White, surfaceDim = n(0.88f, 0.15f),
        surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = n(0.985f, 0.40f),
        surfaceContainerHigh = n(0.955f, 0.25f), surfaceContainerHighest = n(0.92f, 0.20f),
        inverseSurface = n(0.16f, 0.18f), inverseOnSurface = n(0.96f, 0.20f),
        outline = n(0.52f, 0.10f), outlineVariant = n(0.88f, 0.18f),
        error = Color(0xFFBA1A1A), onError = Color.White, errorContainer = Color(0xFFFFE4E1), onErrorContainer = Color(0xFF600B08),
    )
}

private val ExplorerTypography = Typography().run {
    fun TextStyle.tune(weight: FontWeight, spacing: Double = 0.0) = copy(fontWeight = weight, letterSpacing = spacing.sp)
    copy(
        headlineMedium = headlineMedium.tune(FontWeight.Bold, -0.6),
        headlineSmall = headlineSmall.tune(FontWeight.Bold, -0.4),
        titleLarge = titleLarge.tune(FontWeight.Bold, -0.3).copy(fontSize = 21.sp),
        titleMedium = titleMedium.tune(FontWeight.SemiBold, -0.1),
        titleSmall = titleSmall.tune(FontWeight.SemiBold),
        bodyLarge = bodyLarge.tune(FontWeight.Normal),
        bodyMedium = bodyMedium.tune(FontWeight.Normal),
        bodySmall = bodySmall.tune(FontWeight.Normal),
        labelLarge = labelLarge.tune(FontWeight.SemiBold),
        labelMedium = labelMedium.tune(FontWeight.Medium),
        labelSmall = labelSmall.tune(FontWeight.Medium),
    )
}

private val ExplorerShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(26.dp),
)

@Composable
fun ExplorerTheme(mode: ThemeMode, accent: Accent = Accent.BLUE, amoled: Boolean = false, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val ctx = LocalContext.current
    val scheme = if (accent == Accent.DYNAMIC && Build.VERSION.SDK_INT >= 31) {
        val base = if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        if (dark && amoled) base.copy(background = Color.Black, surface = Color.Black) else base
    } else remember(accent, dark, amoled) { scheme(accent, dark, amoled) }

    // Ikone v vrstici stanja sledijo temi aplikacije, ne temi sistema.
    val view = LocalView.current
    (view.context as? Activity)?.window?.let { window ->
        SideEffect {
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalDarkTheme provides dark) {
        MaterialTheme(colorScheme = scheme, typography = ExplorerTypography, shapes = ExplorerShapes, content = content)
    }
}
