package com.screenprotector.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** 极简暗色：4 级灰 + 1 个主色，和屏保的黑底保持一致。 */
private val ScreenProtectorColors = darkColorScheme(
    primary = Color(0xFF7C4DFF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3A2A6E),
    onPrimaryContainer = Color(0xFFE6E6EC),
    background = Color(0xFF0B0B0F),
    onBackground = Color(0xFFE6E6EC),
    surface = Color(0xFF14141A),
    onSurface = Color(0xFFE6E6EC),
    surfaceVariant = Color(0xFF1C1C24),
    onSurfaceVariant = Color(0xFF8A8A99),
    outline = Color(0xFF26262F),
    outlineVariant = Color(0xFF26262F),
    error = Color(0xFFFF5370),
    onError = Color.White
)

private val ScreenProtectorTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun ScreenProtectorTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ScreenProtectorColors,
        typography = ScreenProtectorTypography,
        content = content
    )
}
