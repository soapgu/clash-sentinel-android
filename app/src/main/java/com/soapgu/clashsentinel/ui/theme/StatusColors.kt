package com.soapgu.clashsentinel.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

enum class StatusTone {
    SUCCESS,
    WARNING,
    DANGER,
    NEUTRAL,
}

@Immutable
data class ToneColorSet(
    val container: Color,
    val onContainer: Color,
    val accent: Color,
)

@Immutable
data class SemanticColors(
    val success: ToneColorSet,
    val warning: ToneColorSet,
    val danger: ToneColorSet,
    val neutral: ToneColorSet,
) {
    fun forTone(tone: StatusTone): ToneColorSet = when (tone) {
        StatusTone.SUCCESS -> success
        StatusTone.WARNING -> warning
        StatusTone.DANGER -> danger
        StatusTone.NEUTRAL -> neutral
    }
}

val LightSemanticColors = SemanticColors(
    success = ToneColorSet(
        container = Color(0xFFE6F4EA),
        onContainer = Color(0xFF0D652D),
        accent = Color(0xFF1E8E3E),
    ),
    warning = ToneColorSet(
        container = Color(0xFFFEF7E0),
        onContainer = Color(0xFF8C5300),
        accent = Color(0xFFD98200),
    ),
    danger = ToneColorSet(
        container = Color(0xFFFCE8E6),
        onContainer = Color(0xFFA50E0E),
        accent = Color(0xFFD93025),
    ),
    neutral = ToneColorSet(
        container = Color(0xFFECEEF1),
        onContainer = Color(0xFF44474E),
        accent = Color(0xFF74777F),
    ),
)

val DarkSemanticColors = SemanticColors(
    success = ToneColorSet(
        container = Color(0xFF133822),
        onContainer = Color(0xFF81C995),
        accent = Color(0xFF5BB974),
    ),
    warning = ToneColorSet(
        container = Color(0xFF3E2C0A),
        onContainer = Color(0xFFFDD663),
        accent = Color(0xFFF9AB00),
    ),
    danger = ToneColorSet(
        container = Color(0xFF441616),
        onContainer = Color(0xFFF6AEA9),
        accent = Color(0xFFEA4335),
    ),
    neutral = ToneColorSet(
        container = Color(0xFF2B2D31),
        onContainer = Color(0xFFC4C6D0),
        accent = Color(0xFF8E9099),
    ),
)

val LocalSemanticColors = staticCompositionLocalOf { LightSemanticColors }
