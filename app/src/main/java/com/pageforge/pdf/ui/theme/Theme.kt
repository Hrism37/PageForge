package com.pageforge.pdf.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

private val Moss = Color(0xFF1F4B43)
private val MossLight = Color(0xFF2E6A5E)
private val Sand = Color(0xFFC8A96A)
private val Paper = Color(0xFFFBF9F7)
private val Ink = Color(0xFF1C1B1A)
private val NightPaper = Color(0xFF131413)

private val LightColors = lightColorScheme(
    primary = Moss,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E7E0),
    onPrimaryContainer = Color(0xFF08201B),
    secondary = Color(0xFF586A63),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE5E1),
    onSecondaryContainer = Color(0xFF16201C),
    tertiary = Sand,
    onTertiary = Color(0xFF2A1F06),
    background = Paper,
    onBackground = Ink,
    surface = Color(0xFFF6F3F0),
    onSurface = Ink,
    surfaceVariant = Color(0xFFE7E2DC),
    onSurfaceVariant = Color(0xFF48433D),
    outline = Color(0xFF7C766E),
    outlineVariant = Color(0xFFD2CCC4),
    error = Color(0xFFB3261E)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8FCBB0),
    onPrimary = Color(0xFF04211B),
    primaryContainer = Color(0xFF1D4A41),
    onPrimaryContainer = Color(0xFFD3E7E0),
    secondary = Color(0xFFB6C7C0),
    onSecondary = Color(0xFF1D2B26),
    secondaryContainer = Color(0xFF33443E),
    onSecondaryContainer = Color(0xFFDCE5E1),
    tertiary = Color(0xFFE0C48C),
    onTertiary = Color(0xFF3B2F13),
    background = NightPaper,
    onBackground = Color(0xFFE6E2DD),
    surface = Color(0xFF191A19),
    onSurface = Color(0xFFE6E2DD),
    surfaceVariant = Color(0xFF2A2B29),
    onSurfaceVariant = Color(0xFFC4C0BA),
    outline = Color(0xFF8D8982),
    outlineVariant = Color(0xFF3E3F3C)
)

private val AppTypography = Typography(
    titleLarge = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp)
)

@Composable
fun PageForgeTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (darkTheme) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        val context = LocalContext.current
        SideEffect {
            val window = (context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }
    MaterialTheme(colorScheme = colors, typography = AppTypography, content = content)
}
