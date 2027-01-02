package eu.kanade.presentation.theme.colorscheme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

internal abstract class BaseColorScheme {

    abstract val darkScheme: ColorScheme
    abstract val lightScheme: ColorScheme

    // Cannot be pure black as there's content scrolling behind it
    // https://m3.material.io/components/navigation-bar/guidelines#90615a71-607e-485e-9e09-778bfc080563
    private val surfaceContainer = Color(0xFF0C0C0C)
    private val surfaceContainerHigh = Color(0xFF131313)
    private val surfaceContainerHighest = Color(0xFF1B1B1B)

    fun getColorScheme(
        isDark: Boolean,
        isAmoled: Boolean,
    ): ColorScheme {
        if (!isDark) return lightScheme

        if (!isAmoled) return darkScheme

        // Full AMOLED treatment in this single copy, so it also applies to
        // Monet: previously the surface containers were only flattened when
        // the caller passed overrideDarkSurfaceContainers, which Monet never
        // did, and roles like surfaceDim or primaryContainer kept the dark
        // scheme's tinted values. inversePrimary is the one inverse role left
        // from the dark scheme: its values are already the accent chosen to
        // sit on a light inverse surface.
        return darkScheme.copy(
            background = Color.Black,
            onBackground = Color.White,
            surface = Color.Black,
            onSurface = Color.White,
            surfaceDim = Color.Black,
            surfaceBright = surfaceContainerHighest,
            surfaceVariant = surfaceContainer, // Navigation bar background (ThemePrefWidget)
            surfaceContainerLowest = surfaceContainer,
            surfaceContainerLow = surfaceContainer,
            surfaceContainer = surfaceContainer, // Navigation bar background
            surfaceContainerHigh = surfaceContainerHigh,
            surfaceContainerHighest = surfaceContainerHighest,
            primaryContainer = surfaceContainer,
            onPrimaryContainer = Color.White,
            inverseSurface = Color.White,
            inverseOnSurface = Color.Black,
            outlineVariant = surfaceContainerHighest,
            scrim = Color.Black,
        )
    }
}
