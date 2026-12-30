package com.auranotes.android.core.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Immutable
data class AuraPalette(
    val isDark: Boolean,
    val desk: Color,
    val deskDot: Color,
    val paper: Color,
    val tabletPaper: Color,
    val surfaceSolid: Color,
    val glassTint: Color,
    val glassThickTint: Color,
    val glassRimTop: Color,
    val glassRimBottom: Color,
    val glassRimBorder: Color,
    val glassShadow: Color,
    val uiText: Color,
    val uiMuted: Color,
    val uiAccent: Color,
    val uiActive: Color,
    val uiLine: Color,
    val ribbonHover: Color,
    val warning: Color,
    val danger: Color,
    val dangerBg: Color,
    val pinnedAmber: Color,
    val pinnedBg: Color,
    val paperOutline: Color,
    val scrim: Color
)

val LightAuraPalette = AuraPalette(
    isDark = false,
    desk = Color(0xFFEFEEE9),
    deskDot = Color(0x120F172A),
    paper = Color(0xFFFFFEFB),
    tabletPaper = Color(0xFFFFFDF8),
    surfaceSolid = Color(0xFFFFFFFF),
    glassTint = Color(0xFFFFFFFF),
    glassThickTint = Color(0xFFFFFFFF),
    glassRimTop = Color(0xEBFFFFFF),
    glassRimBottom = Color(0x73FFFFFF),
    glassRimBorder = Color(0x80FFFFFF),
    glassShadow = Color(0x241F1530),
    uiText = Color(0xFF201B2E),
    uiMuted = Color(0xFF5D556E),
    uiAccent = Color(0xFF5E32A8),
    uiActive = Color(0x267C4BC1),
    uiLine = Color(0x1F382456),
    ribbonHover = Color(0x1A7C4BC1),
    warning = Color(0xFFC54A28),
    danger = Color(0xFFB91C1C),
    dangerBg = Color(0xFFFFE4E6),
    pinnedAmber = Color(0xFFD97706),
    pinnedBg = Color(0xFFFEF3C7),
    paperOutline = Color(0x170F172A),
    scrim = Color(0x33000000)
)

val DarkAuraPalette = AuraPalette(
    isDark = true,
    desk = Color(0xFF141319),
    deskDot = Color(0x0EFFFFFF),
    paper = Color(0xFF1C1C1F),
    tabletPaper = Color(0xFF201F26),
    surfaceSolid = Color(0xFF25232F),
    glassTint = Color(0xFF201E2C),
    glassThickTint = Color(0xFF1C1A28),
    glassRimTop = Color(0x47FFFFFF),
    glassRimBottom = Color(0x14FFFFFF),
    glassRimBorder = Color(0x29FFFFFF),
    glassShadow = Color(0x7A000000),
    uiText = Color(0xFFF3EEF9),
    uiMuted = Color(0xFFC2B7D0),
    uiAccent = Color(0xFFE1CCFF),
    uiActive = Color(0x38B788FF),
    uiLine = Color(0x1FFFFFFF),
    ribbonHover = Color(0x24B381FF),
    warning = Color(0xFFFFB89B),
    danger = Color(0xFFFCA5A5),
    dangerBg = Color(0x33EF4444),
    pinnedAmber = Color(0xFFFBBF24),
    pinnedBg = Color(0x2DF59E0B),
    paperOutline = Color(0x14FFFFFF),
    scrim = Color(0x66000000)
)

data class SwatchColor(val name: String, val hex: String?)

val PAGE_COLORS: List<SwatchColor> = listOf(
    SwatchColor("Default", null),
    SwatchColor("Ivory", "#faf7f0"),
    SwatchColor("Sand", "#f0e9dd"),
    SwatchColor("Sage", "#e6ecdf"),
    SwatchColor("Mist", "#e2eaed"),
    SwatchColor("Smoke", "#e7e8ea"),
    SwatchColor("Lavender", "#e9e6f0"),
    SwatchColor("Blush", "#f2e4e1"),
    SwatchColor("Clay", "#ecdfd5")
)

val INK_PALETTE: List<SwatchColor> = listOf(
    SwatchColor("Pure White", "#ffffff"),
    SwatchColor("Platinum", "#e2e8f0"),
    SwatchColor("Charcoal", "#1e293b"),
    SwatchColor("Pure Black", "#000000"),
    SwatchColor("Ocean Blue", "#2563eb"),
    SwatchColor("Midnight Navy", "#1e3a8a"),
    SwatchColor("Emerald", "#059669"),
    SwatchColor("Crimson", "#dc2626"),
    SwatchColor("Violet", "#7c3aed"),
    SwatchColor("Amber", "#d97706")
)

val HIGHLIGHTER_PALETTE: List<SwatchColor> = listOf(
    SwatchColor("Yellow", "#fef08a"),
    SwatchColor("Green", "#86efac"),
    SwatchColor("Blue", "#93c5fd"),
    SwatchColor("Purple", "#d8b4fe"),
    SwatchColor("Pink", "#f472b6"),
    SwatchColor("Orange", "#fdba74")
)

val SETTINGS_QUICK_INK: List<SwatchColor> = listOf(
    SwatchColor("Charcoal", "#1e293b"),
    SwatchColor("Black", "#000000"),
    SwatchColor("Ocean Blue", "#2563eb"),
    SwatchColor("Violet", "#7c3aed"),
    SwatchColor("Emerald", "#059669"),
    SwatchColor("Crimson", "#dc2626"),
    SwatchColor("Amber", "#d97706"),
    SwatchColor("White", "#ffffff")
)

val PEN_SIZE_PRESETS = listOf(2.0, 4.0, 7.0, 12.0)
val ERASER_SIZE_PRESETS = listOf(12.0, 24.0, 36.0, 56.0)

fun parseHexColor(hex: String?, fallback: Int = android.graphics.Color.parseColor("#1e293b")): Int {
    if (hex.isNullOrBlank()) return fallback
    return runCatching {
        val clean = if (hex.startsWith("#")) hex else "#$hex"
        android.graphics.Color.parseColor(clean)
    }.getOrDefault(fallback)
}

fun parseComposeColor(hex: String?, fallback: Color = Color(0xFF1E293B)): Color =
    Color(parseHexColor(hex, fallback.toArgb()))

fun isLightHex(hex: String): Boolean {
    val c = parseHexColor(hex)
    val r = android.graphics.Color.red(c) / 255.0
    val g = android.graphics.Color.green(c) / 255.0
    val b = android.graphics.Color.blue(c) / 255.0
    val lum = 0.2126 * r + 0.7152 * g + 0.0722 * b
    return lum > 0.45
}

/**
 * Computes the rendered Android ARGB color for a paper sheet, matching Section 6.2
 * adaptive dark tinting when the app is in dark mode.
 */
fun resolvePaperColorInt(pageColorHex: String?, isDark: Boolean, isTablet: Boolean): Int {
    if (pageColorHex.isNullOrBlank()) {
        return when {
            isDark && isTablet -> 0xFF201F26.toInt()
            isDark -> 0xFF1C1C1F.toInt()
            isTablet -> 0xFFFFFDF8.toInt()
            else -> 0xFFFFFEFB.toInt()
        }
    }
    val base = parseHexColor(pageColorHex, 0xFFFFFEFB.toInt())
    if (!isDark) return base
    // Mix 30% page color with 70% #121214 in dark mode for comfortable night reading
    val darkBase = 0xFF121214.toInt()
    val r = (android.graphics.Color.red(base) * 0.30 + android.graphics.Color.red(darkBase) * 0.70).roundToInt()
    val g = (android.graphics.Color.green(base) * 0.30 + android.graphics.Color.green(darkBase) * 0.70).roundToInt()
    val b = (android.graphics.Color.blue(base) * 0.30 + android.graphics.Color.blue(darkBase) * 0.70).roundToInt()
    return android.graphics.Color.rgb(r, g, b)
}

/**
 * Visually lifts dark non-highlighter ink on an untinted dark sheet without mutating saved hex.
 * Uses pure ARGB bit math so it runs identically on Android and JVM unit tests.
 */
fun liftDarkSheetInkColor(colorInt: Int): Int {
    val a = (colorInt ushr 24) and 0xFF
    val r = (colorInt ushr 16) and 0xFF
    val g = (colorInt ushr 8) and 0xFF
    val b = colorInt and 0xFF
    val peak = max(r, max(g, b))
    val amount = max(0.0, 1.0 - peak / 180.0)
    if (amount <= 0.0) return colorInt
    val factor = 0.35 + 0.5 * amount
    val nr = min(255, (r + (255 - r) * factor).roundToInt())
    val ng = min(255, (g + (255 - g) * factor).roundToInt())
    val nb = min(255, (b + (255 - b) * factor).roundToInt())
    return (a shl 24) or (nr shl 16) or (ng shl 8) or nb
}
