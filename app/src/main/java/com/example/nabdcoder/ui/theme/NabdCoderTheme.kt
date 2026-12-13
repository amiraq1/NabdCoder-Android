package com.example.nabdcoder.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF315A62),
    secondary = Color(0xFF76566A),
    background = Color(0xFFF6F8F7),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF172124),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9CCBD1),
    secondary = Color(0xFFE2B7D0),
    background = Color(0xFF11191B),
    surface = Color(0xFF172124),
    onSurface = Color(0xFFE2E8E9),
)

@Composable
fun NabdCoderTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
