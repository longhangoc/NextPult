package io.github.longhangoc.nextpult

import android.graphics.Color.TRANSPARENT
import android.os.Build
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Pages sit on [surface], cards on [surfaceContainerLow]: white on grey, or lighter on dark.
private val BlueLight = lightColorScheme(
    primary = Color(0xFF0B57D0), primaryContainer = Color(0xFFDCE8FD), onPrimaryContainer = Color(0xFF0A2E6B),
    secondaryContainer = Color(0xFFDCE8FD), onSecondaryContainer = Color(0xFF0A2E6B),
    background = Color(0xFFF3F5F9), surface = Color(0xFFF3F5F9), onSurface = Color(0xFF181C22),
    surfaceVariant = Color(0xFFE3E7EE), onSurfaceVariant = Color(0xFF4A5261),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFEBEEF4),
    surfaceContainerHigh = Color(0xFFE7EBF2), surfaceContainerHighest = Color(0xFFE1E6EE),
    outline = Color(0xFF687182), outlineVariant = Color(0xFFDDE2EA),
    errorContainer = Color(0xFFFCE4E2), onErrorContainer = Color(0xFF7A1410),
)
private val BlueDark = darkColorScheme(
    primary = Color(0xFFA8C7FA), onPrimary = Color(0xFF062E6F), primaryContainer = Color(0xFF1D3A68),
    onPrimaryContainer = Color(0xFFDCE8FD), secondaryContainer = Color(0xFF1D3A68), onSecondaryContainer = Color(0xFFDCE8FD),
    background = Color(0xFF0F1217), surface = Color(0xFF0F1217), onSurface = Color(0xFFE4E7ED),
    surfaceVariant = Color(0xFF2A303A), onSurfaceVariant = Color(0xFFB4BCCA),
    surfaceContainerLowest = Color(0xFF0B0D11), surfaceContainerLow = Color(0xFF1A1E25), surfaceContainer = Color(0xFF1F242C),
    surfaceContainerHigh = Color(0xFF262C35), surfaceContainerHighest = Color(0xFF2F3640),
    outline = Color(0xFF8D96A6), outlineVariant = Color(0xFF2C323C),
    errorContainer = Color(0xFF5C1D1A), onErrorContainer = Color(0xFFFFDAD6),
)

@Composable
fun Theme(activity: MainActivity, tick: Int, content: @Composable () -> Unit) {
    val mode = remember(tick) { activity.store.theme }
    val wallpaper = remember(tick) { activity.store.dynamicColor }
    val dark = when (mode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val colors = when {
        wallpaper && Build.VERSION.SDK_INT >= 31 ->
            if (dark) {
                dynamicDarkColorScheme(activity)
            } else {
                // Same layering as BlueLight, which Android's own light palette has upside down.
                dynamicLightColorScheme(activity).run {
                    copy(background = surfaceContainer, surface = surfaceContainer, surfaceContainerLow = surfaceContainerLowest)
                }
            }
        dark -> BlueDark
        else -> BlueLight
    }
    // The status bar icons must follow the chosen theme, not the system's.
    LaunchedEffect(dark) {
        val bars = SystemBarStyle.auto(TRANSPARENT, TRANSPARENT) { dark }
        activity.enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
    }
    val shapes = Shapes(medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp))
    MaterialTheme(colors, shapes = shapes, content = content)
}
