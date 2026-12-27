package io.github.debridread.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import io.github.debridread.domain.AppAccent
import io.github.debridread.domain.AppThemeMode

@Composable
fun DebridReadTheme(
    accent: AppAccent,
    themeMode: AppThemeMode,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        else -> {
            val primary = when (accent) {
                AppAccent.PURPLE -> if (dark) Color(0xFFD0BCFF) else Color(0xFF6750A4)
                AppAccent.BLUE -> if (dark) Color(0xFFB5C4FF) else Color(0xFF335ECC)
                AppAccent.TEAL -> if (dark) Color(0xFF6AD8C5) else Color(0xFF006A60)
                AppAccent.ORANGE -> if (dark) Color(0xFFFFB77D) else Color(0xFF994400)
                AppAccent.PINK -> if (dark) Color(0xFFFFAFDA) else Color(0xFFA12D73)
            }
            if (dark) {
                darkColorScheme(
                    primary = primary,
                    secondaryContainer = primary.copy(alpha = 0.24f),
                    onSecondaryContainer = Color.White,
                    background = Color(0xFF191719),
                    surface = Color(0xFF191719),
                    surfaceContainerLow = Color(0xFF242125),
                    surfaceContainer = Color(0xFF28242B),
                    surfaceContainerHigh = Color(0xFF322D35),
                    onSurface = Color(0xFFF0E8E2),
                    onSurfaceVariant = Color(0xFFC8BEC6),
                )
            } else {
                lightColorScheme(
                    primary = primary,
                    secondaryContainer = primary.copy(alpha = 0.14f),
                    onSecondaryContainer = Color(0xFF1D1920),
                    background = Color(0xFFFBF8F3),
                    surface = Color(0xFFFBF8F3),
                    surfaceContainerLow = Color(0xFFF3EFE8),
                    surfaceContainer = Color(0xFFF0EBE5),
                    surfaceContainerHigh = Color(0xFFEAE4DD),
                    onSurface = Color(0xFF29232B),
                    onSurfaceVariant = Color(0xFF665D65),
                )
            }
        }
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }

    MaterialTheme(colorScheme = colors, content = content)
}
