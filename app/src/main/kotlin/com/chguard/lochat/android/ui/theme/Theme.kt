package com.chguard.lochat.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.chguard.lochat.android.data.model.AccentPreset
import com.chguard.lochat.android.data.model.ThemeMode

data class LoChatExtendedColors(
    val isDark: Boolean,
    val selfBubble: Color,
    val peerBubble: Color,
    val chatCanvas: Color,
    val onlineBadge: Color,
    val criticalPillBg: Color,
    val criticalPillFg: Color,
    val highlightRowBg: Color,
)

val LocalLoChatColors = staticCompositionLocalOf {
    LoChatExtendedColors(
        isDark = false,
        selfBubble = Color(0xFFE5F4FF),
        peerBubble = LightSurface,
        chatCanvas = LightBackground,
        onlineBadge = Color(0xFF22C55E),
        criticalPillBg = LoChatCriticalPillBg,
        criticalPillFg = LoChatCriticalPillFg,
        highlightRowBg = LoChatHighlightRowTintLight,
    )
}

@Composable
fun LoChatTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accentPreset: AccentPreset = AccentPreset.LOCHAT_BLUE,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val (lightPrimary, darkPrimary, lightSelfBubble, darkSelfBubble) = when (accentPreset) {
        AccentPreset.LOCHAT_BLUE -> QuadColor(
            Color(0xFF1B76E5),
            Color(0xFF5EB1FF),
            Color(0xFFE5F4FF), // --cx-flavor-event-tile-light
            Color(0xFF102539), // --cx-flavor-event-tile-dark
        )
        AccentPreset.LOCHAT_TEAL -> QuadColor(
            LoChatTealStrong,
            LoChatTealDark,
            Color(0xFFECF8F7),
            Color(0xFF0C2D2E),
        )
        AccentPreset.VIOLET -> QuadColor(
            Color(0xFF6348C7),
            Color(0xFFA992FF),
            Color(0xFFF0ECFF),
            Color(0xFF1F183B),
        )
        AccentPreset.AMBER -> QuadColor(
            Color(0xFFC95B0E),
            Color(0xFFFFA45C),
            Color(0xFFFFF2E6),
            Color(0xFF331E0E),
        )
    }

    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = darkPrimary,
            onPrimary = Color(0xFF061B2E),
            primaryContainer = darkPrimary.copy(alpha = 0.22f),
            onPrimaryContainer = Color(0xFFEAF4FF),
            secondary = darkPrimary,
            onSecondary = Color(0xFF061B2E),
            secondaryContainer = DarkSurfaceContainer,
            onSecondaryContainer = DarkTextPrimary,
            background = DarkSurface,
            onBackground = DarkTextPrimary,
            surface = DarkSurface,
            onSurface = DarkTextPrimary,
            surfaceVariant = DarkSurfaceContainer,
            onSurfaceVariant = DarkTextSecondary,
            outline = DarkOutline,
            error = LoChatErrorDark,
        )
    } else {
        lightColorScheme(
            primary = lightPrimary,
            onPrimary = Color.White,
            primaryContainer = lightPrimary.copy(alpha = 0.14f),
            onPrimaryContainer = Color(0xFF082542),
            secondary = lightPrimary,
            onSecondary = Color.White,
            secondaryContainer = LightSurfaceContainer,
            onSecondaryContainer = LightTextPrimary,
            background = LightSurface,
            onBackground = LightTextPrimary,
            surface = LightSurface,
            onSurface = LightTextPrimary,
            surfaceVariant = LightSurfaceContainer,
            onSurfaceVariant = LightTextSecondary,
            outline = LightOutline,
            error = LoChatError,
        )
    }

    val extendedColors = LoChatExtendedColors(
        isDark = darkTheme,
        selfBubble = if (darkTheme) darkSelfBubble else lightSelfBubble,
        peerBubble = if (darkTheme) DarkSurfaceContainer else LightSurface,
        chatCanvas = if (darkTheme) DarkBackground else LightBackground,
        onlineBadge = Color(0xFF22C55E),
        criticalPillBg = LoChatCriticalPillBg,
        criticalPillFg = LoChatCriticalPillFg,
        highlightRowBg = if (darkTheme) LoChatHighlightRowTintDark else LoChatHighlightRowTintLight,
    )

    CompositionLocalProvider(LocalLoChatColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content,
        )
    }
}

private data class QuadColor(
    val a: Color,
    val b: Color,
    val c: Color,
    val d: Color,
)
