@file:Suppress("DEPRECATION")
package com.brahmadeo.supertonic.tts.ui.theme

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
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = androidx.compose.ui.graphics.Color(0xFFF2ADC6),
    onPrimary = androidx.compose.ui.graphics.Color(0xFF59223A),
    primaryContainer = androidx.compose.ui.graphics.Color(0xFF71364D),
    onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFFFFDAE6),
    secondary = androidx.compose.ui.graphics.Color(0xFFDFBBC8),
    background = androidx.compose.ui.graphics.Color(0xFF21191F),
    surface = androidx.compose.ui.graphics.Color(0xFF21191F),
    onSurface = androidx.compose.ui.graphics.Color(0xFFF7E7ED),
    surfaceVariant = androidx.compose.ui.graphics.Color(0xFF3C2C35),
    surfaceContainer = androidx.compose.ui.graphics.Color(0xFF30232B),
    onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFFD8BEC9)
)

private val LightColorScheme = lightColorScheme(
    primary = androidx.compose.ui.graphics.Color(0xFFA43D63),
    onPrimary = androidx.compose.ui.graphics.Color.White,
    primaryContainer = androidx.compose.ui.graphics.Color(0xFFFADCE5),
    onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF542037),
    secondary = androidx.compose.ui.graphics.Color(0xFF79555F),
    background = androidx.compose.ui.graphics.Color(0xFFFFF8F6),
    surface = androidx.compose.ui.graphics.Color(0xFFFFF8F6),
    onSurface = androidx.compose.ui.graphics.Color(0xFF34242C),
    surfaceVariant = androidx.compose.ui.graphics.Color(0xFFF3E5E8),
    surfaceContainer = androidx.compose.ui.graphics.Color(0xFFF4E0E4),
    onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFF78616B)
)

@Composable
fun SupertonicTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    voiceFile: String? = null,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            window?.let {
                val controller = WindowCompat.getInsetsController(it, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = ExpressiveShapes,
        typography = Typography,
        content = content
    )
}
