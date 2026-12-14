package com.example.nabdcoder.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val NabdCoderColors = darkColorScheme(
    primary = Color(0xFFBBA0FF),
    onPrimary = Color(0xFF24163D),
    primaryContainer = Color(0xFF382553),
    onPrimaryContainer = Color(0xFFEBDDFF),
    secondary = Color(0xFF9A7BE8),
    onSecondary = Color(0xFF211536),
    background = Color(0xFF0D0B11),
    surface = Color(0xFF17141E),
    surfaceVariant = Color(0xFF25212D),
    onSurface = Color(0xFFF2EFF7),
    onSurfaceVariant = Color(0xFFC4BED0),
    outline = Color(0xFF756E81),
    outlineVariant = Color(0xFF4A4554),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

@Composable
fun NabdCoderTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NabdCoderColors,
        content = content,
    )
}
