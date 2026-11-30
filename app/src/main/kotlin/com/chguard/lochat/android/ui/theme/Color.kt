package com.chguard.lochat.android.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.abs

// Official LoChat Desktop Brand Tokens (flavor-override.css: #2191ff / #2473ff & #07aa9f)
val LoChatBlue = Color(0xFF2191FF)
val LoChatBlueStrong = Color(0xFF1A73E8)
val LoChatBlueDark = Color(0xFF5EB1FF)

val LoChatTeal = Color(0xFF07AA9F)
val LoChatTealStrong = Color(0xFF008B82)
val LoChatTealDark = Color(0xFF28CFC3)

// Critical Red for @room & @me mention pills (theme-light.css: .mx_AtRoomPill, .mx_UserPill_me)
val LoChatCriticalPillBg = Color(0xFFE02D3C)
val LoChatCriticalPillFg = Color(0xFFFFFFFF)
val LoChatHighlightRowTintLight = Color(0xFFFFF6DB) // --cpd-color-yellow-200
val LoChatHighlightRowTintDark = Color(0xFF2D2414)

// Light Scheme Surfaces & Ink
val LightBackground = Color(0xFFF2F5F8)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceContainer = Color(0xFFE8EEF3)
val LightTextPrimary = Color(0xFF101D26)
val LightTextSecondary = Color(0xFF4C6170)
val LightOutline = Color(0xFFD2DCE4)

// Dark Scheme Surfaces & Ink
val DarkBackground = Color(0xFF0B1117)
val DarkSurface = Color(0xFF111921)
val DarkSurfaceContainer = Color(0xFF182430)
val DarkTextPrimary = Color(0xFFE8F0F6)
val DarkTextSecondary = Color(0xFF93A8B8)
val DarkOutline = Color(0xFF263747)

val LoChatError = Color(0xFFE02D3C)
val LoChatErrorDark = Color(0xFFFF6E6E)

// Official 6-color Matrix / LoChat Username Palette (.mx_Username_color1..6)
private val LightUsernamePalette = listOf(
    Color(0xFF1967D2), // 1: Blue-1200
    Color(0xFF9C1FB8), // 2: Fuchsia-1200
    Color(0xFF00875A), // 3: Green-1200
    Color(0xFFC9246E), // 4: Pink-1200
    Color(0xFFC45508), // 5: Orange-1200
    Color(0xFF007B99), // 6: Cyan-1200
)

private val DarkUsernamePalette = listOf(
    Color(0xFF66B2FF), // 1: Blue
    Color(0xFFE580FF), // 2: Fuchsia
    Color(0xFF3CE0A8), // 3: Green
    Color(0xFFFF7EB6), // 4: Pink
    Color(0xFFFFA352), // 5: Orange
    Color(0xFF4DD8FF), // 6: Cyan
)

/**
 * Computes the deterministic LoChat username / @UserPill color matching `.mx_Username_color1..6`.
 */
fun loChatUsernameColor(userIdOrName: String, isDark: Boolean): Color {
    val key = userIdOrName.trim().lowercase()
    var hash = 0
    for (ch in key) {
        hash = ((hash shl 5) - hash) + ch.code
    }
    val palette = if (isDark) DarkUsernamePalette else LightUsernamePalette
    return palette[abs(hash) % palette.size]
}
