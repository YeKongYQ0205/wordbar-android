package io.github.wordbar.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.wordbar.model.ThemePreset

@Composable
fun WordBarTheme(
    themePreset: ThemePreset = ThemePreset.BLUE,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val palette = ThemePalette.resolve(themePreset, context)

    val colorScheme = when {
        themePreset == ThemePreset.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme(
            primary = palette.end,
            onPrimary = Color.White,
            primaryContainer = palette.start.copy(alpha = 0.28f),
            onPrimaryContainer = Color(0xFFE6EEFF),
            secondary = Color(0xFF8EA6D8),
            background = Color(0xFF11151E),
            surface = Color(0xFF181D29),
            surfaceVariant = Color(0xFF232938),
            onBackground = Color(0xFFECEFF6),
            onSurface = Color(0xFFECEFF6),
            onSurfaceVariant = Color(0xFFA0AAC0),
        )
        else -> lightColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            primaryContainer = palette.accent.copy(alpha = 0.13f),
            onPrimaryContainer = palette.start,
            secondary = Color(0xFF4F5D75),
            background = Color(0xFFF3F6FB),
            surface = Color(0xFFFFFFFF),
            surfaceVariant = Color(0xFFEBF0F8),
            onBackground = Color(0xFF1C2434),
            onSurface = Color(0xFF1C2434),
            onSurfaceVariant = Color(0xFF66738A),
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
