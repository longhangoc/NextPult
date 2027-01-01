package io.github.longhangoc.nextpult

import android.graphics.Color.TRANSPARENT
import android.os.Build
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val BlueLight = lightColorScheme(
    primary = Color(0xFF0B57D0), primaryContainer = Color(0xFFD3E3FD), onPrimaryContainer = Color(0xFF041E49),
    secondaryContainer = Color(0xFFC2E7FF), onSecondaryContainer = Color(0xFF001D35),
)
private val BlueDark = darkColorScheme(
    primary = Color(0xFFA8C7FA), onPrimary = Color(0xFF062E6F), primaryContainer = Color(0xFF0842A0),
    onPrimaryContainer = Color(0xFFD3E3FD), secondaryContainer = Color(0xFF004A77), onSecondaryContainer = Color(0xFFC2E7FF),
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
            if (dark) dynamicDarkColorScheme(activity) else dynamicLightColorScheme(activity)
        dark -> BlueDark
        else -> BlueLight
    }
    // The status bar icons must follow the chosen theme, not the system's.
    LaunchedEffect(dark) {
        val bars = SystemBarStyle.auto(TRANSPARENT, TRANSPARENT) { dark }
        activity.enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
    }
    val shapes = Shapes(medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(28.dp))
    MaterialTheme(colors, shapes = shapes, content = content)
}
