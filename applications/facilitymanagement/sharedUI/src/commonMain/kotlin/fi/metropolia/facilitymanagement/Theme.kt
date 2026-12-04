package fi.metropolia.facilitymanagement

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import fi.metropolia.facilitymanagement.data.settings.ThemeMode

/**
 * App colours. [navy] is the accent for text and icons; [accent] is the fill for buttons and selected
 * items (white content on it). Dark values keep at least 4.5:1 contrast for text on [surface]/[canvas].
 */
@Immutable
internal data class WePalette(
    val dark: Boolean,
    val navy: Color, val teal: Color, val primary: Color, val accent: Color,
    val canvas: Color, val surface: Color, val ink: Color, val muted: Color, val border: Color,
    val softBlue: Color, val sectionBlue: Color, val chipBlue: Color,
    val greenBg: Color, val greenFg: Color, val purpleBg: Color, val purpleFg: Color,
    val redBg: Color, val redFg: Color, val blueBg: Color, val blueFg: Color,
    val navIndicator: Color, val logoBg: Color, val avatarBg: Color, val neutralChip: Color,
    val scanRing1: Color, val scanRing2: Color, val scanRing3: Color,
    val chatWallpaper: Color, val chatBubbleMine: Color, val chatBubbleTheirs: Color,
    val chatMeta: Color, val chatReadTick: Color, val chatUnread: Color,
    /** Bar marks on the dashboard (validated: lightness band, ≥ 3:1 against [surface]). */
    val chart: Color,
)

internal val LightPalette = WePalette(
    dark = false,
    navy = Color(0xFF063B52), teal = Color(0xFF087EA4), primary = Color(0xFF0B6FA4), accent = Color(0xFF063B52),
    canvas = Color(0xFFF2F4F5), surface = Color.White, ink = Color(0xFF17232B), muted = Color(0xFF5E6B74), border = Color(0xFFE3E7EA),
    softBlue = Color(0xFFE5F0F8), sectionBlue = Color(0xFFE8F0FA), chipBlue = Color(0xFFD6E9F8),
    greenBg = Color(0xFFE6F6EE), greenFg = Color(0xFF1B7A50), purpleBg = Color(0xFFF3E8FB), purpleFg = Color(0xFF8040B8),
    redBg = Color(0xFFFDE8EA), redFg = Color(0xFFB4233A), blueBg = Color(0xFFDDEBFA), blueFg = Color(0xFF1D5F9E),
    navIndicator = Color(0xFFE5F3F7), logoBg = Color(0xFFE6F3F7), avatarBg = Color(0xFFE8EEF0), neutralChip = Color(0xFFEDEFF1),
    scanRing1 = Color(0xFFF3FAFC), scanRing2 = Color(0xFFE7F5F9), scanRing3 = Color(0xFFCFEAF2),
    chatWallpaper = Color(0xFFEFEAE2), chatBubbleMine = Color(0xFFD9FDD3), chatBubbleTheirs = Color.White,
    chatMeta = Color(0xFF5F6F78), chatReadTick = Color(0xFF2E9FD6), chatUnread = Color(0xFF128C4B),
    chart = Color(0xFF087EA4),
)

internal val DarkPalette = WePalette(
    dark = true,
    navy = Color(0xFF8CCBEA), teal = Color(0xFF4FB8DA), primary = Color(0xFF6DB6E0), accent = Color(0xFF1F6E93),
    canvas = Color(0xFF0F1417), surface = Color(0xFF1A2126), ink = Color(0xFFE6EBEE), muted = Color(0xFFA3AFB7), border = Color(0xFF2C363D),
    softBlue = Color(0xFF1D2C36), sectionBlue = Color(0xFF1B2A35), chipBlue = Color(0xFF22394A),
    greenBg = Color(0xFF173A2B), greenFg = Color(0xFF7BD8A8), purpleBg = Color(0xFF33244A), purpleFg = Color(0xFFD2A8F2),
    redBg = Color(0xFF4A1F25), redFg = Color(0xFFFF9AA5), blueBg = Color(0xFF1C3350), blueFg = Color(0xFF9CC7F2),
    navIndicator = Color(0xFF1F3B47), logoBg = Color(0xFF1F3B47), avatarBg = Color(0xFF2A353C), neutralChip = Color(0xFF2A333A),
    scanRing1 = Color(0xFF15232A), scanRing2 = Color(0xFF183039), scanRing3 = Color(0xFF1D4250),
    chatWallpaper = Color(0xFF0B141A), chatBubbleMine = Color(0xFF005C4B), chatBubbleTheirs = Color(0xFF1F2C34),
    chatMeta = Color(0xFF9AAAB3), chatReadTick = Color(0xFF53BDEB), chatUnread = Color(0xFF25D366),
    chart = Color(0xFF3AA6CB),
)

/** Holds the active palette as snapshot state, so every screen recomposes when the theme changes. */
internal object WeTheme {
    var palette: WePalette by mutableStateOf(LightPalette)
}

internal fun paletteFor(mode: ThemeMode, systemDark: Boolean): WePalette = when (mode) {
    ThemeMode.Light -> LightPalette
    ThemeMode.Dark -> DarkPalette
    ThemeMode.System -> if (systemDark) DarkPalette else LightPalette
}

/** Applies [mode] to [WeColors] and to Material components (text fields, chips, dialogs). */
@Composable
internal fun WeCleanTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val palette = paletteFor(mode, isSystemInDarkTheme())
    // Set before the content composes, so the first frame already has the right colours.
    if (WeTheme.palette != palette) WeTheme.palette = palette
    val scheme = if (palette.dark) darkColorScheme(
        primary = palette.navy, onPrimary = Color(0xFF00334A), primaryContainer = palette.accent, onPrimaryContainer = Color.White,
        secondary = palette.teal, background = palette.canvas, onBackground = palette.ink,
        surface = palette.surface, onSurface = palette.ink, surfaceVariant = palette.neutralChip, onSurfaceVariant = palette.muted,
        surfaceContainer = palette.surface, surfaceContainerHigh = palette.surface, surfaceContainerLow = palette.surface,
        secondaryContainer = palette.navIndicator, onSecondaryContainer = palette.ink,
        outline = palette.muted, outlineVariant = palette.border, error = palette.redFg,
    ) else lightColorScheme(
        primary = palette.navy, onPrimary = Color.White, primaryContainer = palette.chipBlue, onPrimaryContainer = palette.navy,
        secondary = palette.teal, background = palette.canvas, onBackground = palette.ink,
        surface = palette.surface, onSurface = palette.ink, surfaceVariant = palette.neutralChip, onSurfaceVariant = palette.muted,
        secondaryContainer = palette.navIndicator, onSecondaryContainer = palette.navy,
        outline = palette.muted, outlineVariant = palette.border, error = palette.redFg,
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Colour names used by the screens; they follow the active [WeTheme.palette]. */
internal object WeColors {
    private val p get() = WeTheme.palette

    val Navy get() = p.navy
    val Teal get() = p.teal
    val Primary get() = p.primary
    /** Fill for buttons / selected items; content on it is [OnAccent]. */
    val Accent get() = p.accent
    val OnAccent = Color.White
    val Canvas get() = p.canvas
    /** Cards, bars and sheets (was Color.White). */
    val Surface get() = p.surface
    val Ink get() = p.ink
    val Muted get() = p.muted
    val Border get() = p.border
    val SoftBlue get() = p.softBlue
    val SectionBlue get() = p.sectionBlue
    val ChipBlue get() = p.chipBlue

    val GreenBg get() = p.greenBg; val GreenFg get() = p.greenFg
    val PurpleBg get() = p.purpleBg; val PurpleFg get() = p.purpleFg
    val RedBg get() = p.redBg; val RedFg get() = p.redFg
    val BlueBg get() = p.blueBg; val BlueFg get() = p.blueFg

    // Surfaces & accents
    val NavIndicator get() = p.navIndicator
    val LogoBg get() = p.logoBg
    val AvatarBg get() = p.avatarBg
    val NeutralChip get() = p.neutralChip
    val ScanRing1 get() = p.scanRing1
    val ScanRing2 get() = p.scanRing2
    val ScanRing3 get() = p.scanRing3
    val Chart get() = p.chart

    // Chat (WhatsApp-like)
    val ChatWallpaper get() = p.chatWallpaper
    val ChatBubbleMine get() = p.chatBubbleMine
    val ChatBubbleTheirs get() = p.chatBubbleTheirs
    val ChatMeta get() = p.chatMeta
    val ChatReadTick get() = p.chatReadTick
    val ChatUnread get() = p.chatUnread
}
