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
    // Neutral charcoal (no blue tint), one muted brand blue for fills, near-neutral icons/headings,
    // quiet status colours. All text ≥ 6:1 on [surface].
    dark = true,
    navy = Color(0xFFD5DEE3), teal = Color(0xFF7DB2C6), primary = Color(0xFF8CB8CC), accent = Color(0xFF2E6479),
    canvas = Color(0xFF121314), surface = Color(0xFF1B1D1F), ink = Color(0xFFECEEEF), muted = Color(0xFFA0A5AA), border = Color(0xFF2D3033),
    softBlue = Color(0xFF1F2326), sectionBlue = Color(0xFF1E2124), chipBlue = Color(0xFF25292D),
    greenBg = Color(0xFF1D2A23), greenFg = Color(0xFF8CCBA6), purpleBg = Color(0xFF262230), purpleFg = Color(0xFFBFA8DE),
    redBg = Color(0xFF2E1E20), redFg = Color(0xFFF0A0A6), blueBg = Color(0xFF1F2833), blueFg = Color(0xFFA3C2DF),
    navIndicator = Color(0xFF2A2E32), logoBg = Color(0xFF24282B), avatarBg = Color(0xFF2A2D30), neutralChip = Color(0xFF26292C),
    scanRing1 = Color(0xFF1D2022), scanRing2 = Color(0xFF202427), scanRing3 = Color(0xFF262B2F),
    chatWallpaper = Color(0xFF0F1112), chatBubbleMine = Color(0xFF24463F), chatBubbleTheirs = Color(0xFF222528),
    chatMeta = Color(0xFF9EA4A8), chatReadTick = Color(0xFF6FB3D6), chatUnread = Color(0xFF5CC08A),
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
    /** Main action buttons: brand blue in light; in dark the muted [Accent] (no glowing pastel fill). */
    val ButtonFill get() = if (p.dark) p.accent else p.primary
    /** Centre of the NFC/barcode scan target: teal in light; muted [Accent] in dark (no pastel glow). */
    val ScanDisc get() = if (p.dark) p.accent else p.teal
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
