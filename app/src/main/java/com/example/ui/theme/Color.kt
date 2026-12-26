package com.example.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Fallback Developer Teal + Deep Slate palette (used pre-Android 12 or when dynamic color is off)
val PocketGitLightColorScheme = lightColorScheme(
    primary = Color(0xFF006B63),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFA6F2E8),
    onPrimaryContainer = Color(0xFF00201D),
    secondary = Color(0xFF4A6360),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCCE8E4),
    onSecondaryContainer = Color(0xFF05201D),
    tertiary = Color(0xFF3E6178),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC2E7FF),
    onTertiaryContainer = Color(0xFF001E2F),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF4F8F9),
    onBackground = Color(0xFF141D1E),
    surface = Color(0xFFF4F8F9),
    onSurface = Color(0xFF141D1E),
    surfaceVariant = Color(0xFFDAE5E3),
    onSurfaceVariant = Color(0xFF3F4948),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEEF3F4),
    surfaceContainer = Color(0xFFE7EEEF),
    surfaceContainerHigh = Color(0xFFE1E9EA),
    surfaceContainerHighest = Color(0xFFDBE3E4),
    outline = Color(0xFF6F7978),
    outlineVariant = Color(0xFFBEC9C7),
)

val PocketGitDarkColorScheme = darkColorScheme(
    primary = Color(0xFF5EEAD4),
    onPrimary = Color(0xFF003732),
    primaryContainer = Color(0xFF00504A),
    onPrimaryContainer = Color(0xFF99F6E4),
    secondary = Color(0xFFB1CCC8),
    onSecondary = Color(0xFF1C3532),
    secondaryContainer = Color(0xFF324B48),
    onSecondaryContainer = Color(0xFFCCE8E4),
    tertiary = Color(0xFFA6CBE4),
    onTertiary = Color(0xFF093248),
    tertiaryContainer = Color(0xFF254960),
    onTertiaryContainer = Color(0xFFC2E7FF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0B1518),
    onBackground = Color(0xFFDDE4E5),
    surface = Color(0xFF0B1518),
    onSurface = Color(0xFFDDE4E5),
    surfaceVariant = Color(0xFF3F4948),
    onSurfaceVariant = Color(0xFFBEC9C7),
    surfaceContainerLowest = Color(0xFF070F12),
    surfaceContainerLow = Color(0xFF111E22),
    surfaceContainer = Color(0xFF152429),
    surfaceContainerHigh = Color(0xFF1E2F35),
    surfaceContainerHighest = Color(0xFF283B42),
    outline = Color(0xFF889391),
    outlineVariant = Color(0xFF3F4948),
)

@Immutable
data class SyntaxColors(
    val keyword: Color,
    val string: Color,
    val comment: Color,
    val number: Color,
    val type: Color,
    val annotation: Color,
    val tag: Color,
    val functionName: Color,
    val defaultText: Color,
)

@Immutable
data class PocketGitExtraColors(
    val codeSurface: Color,
    val codeGutter: Color,
    val codeBorder: Color,
    val codeLineNumber: Color,
    val diffAddedBg: Color,
    val diffAddedAccent: Color,
    val diffRemovedBg: Color,
    val diffRemovedAccent: Color,
    val diffHunkBg: Color,
    val diffHunkAccent: Color,
    val conflictBg: Color,
    val conflictAccent: Color,
    val successBg: Color,
    val successAccent: Color,
    val branchLanes: List<Color>,
    val syntax: SyntaxColors,
)

val LightPocketGitExtraColors = PocketGitExtraColors(
    codeSurface = Color(0xFFFAFDFD),
    codeGutter = Color(0xFFF0F5F6),
    codeBorder = Color(0xFFDDE6E8),
    codeLineNumber = Color(0xFF6B7B7E),
    diffAddedBg = Color(0xFFE6F4EA),
    diffAddedAccent = Color(0xFF137333),
    diffRemovedBg = Color(0xFFFCE8E6),
    diffRemovedAccent = Color(0xFFC5221F),
    diffHunkBg = Color(0xFFE8F0FE),
    diffHunkAccent = Color(0xFF1967D2),
    conflictBg = Color(0xFFFEF7E0),
    conflictAccent = Color(0xFFB06000),
    successBg = Color(0xFFE6F4EA),
    successAccent = Color(0xFF137333),
    branchLanes = listOf(
        Color(0xFF00796B), // Teal
        Color(0xFF1D4ED8), // Blue
        Color(0xFFD97706), // Amber
        Color(0xFF7C3AED), // Violet
        Color(0xFFBE123C), // Rose
        Color(0xFF0369A1), // Sky
    ),
    syntax = SyntaxColors(
        keyword = Color(0xFF005CC5),
        string = Color(0xFF116329),
        comment = Color(0xFF6A737D),
        number = Color(0xFFB35900),
        type = Color(0xFF6F42C1),
        annotation = Color(0xFF953800),
        tag = Color(0xFF116329),
        functionName = Color(0xFF8250DF),
        defaultText = Color(0xFF1F2933),
    ),
)

val DarkPocketGitExtraColors = PocketGitExtraColors(
    codeSurface = Color(0xFF0D171B),
    codeGutter = Color(0xFF101D22),
    codeBorder = Color(0xFF21343B),
    codeLineNumber = Color(0xFF6E868C),
    diffAddedBg = Color(0xFF12331E),
    diffAddedAccent = Color(0xFF81C995),
    diffRemovedBg = Color(0xFF3C1618),
    diffRemovedAccent = Color(0xFFF28B82),
    diffHunkBg = Color(0xFF1A2B45),
    diffHunkAccent = Color(0xFF8AB4F8),
    conflictBg = Color(0xFF3B2E12),
    conflictAccent = Color(0xFFFDD663),
    successBg = Color(0xFF12331E),
    successAccent = Color(0xFF81C995),
    branchLanes = listOf(
        Color(0xFF2DD4BF), // Mint Teal
        Color(0xFF60A5FA), // Sky Blue
        Color(0xFFFBBF24), // Amber
        Color(0xFFC084FC), // Lavender
        Color(0xFFFB7185), // Coral Rose
        Color(0xFF38BDF8), // Cyan
    ),
    syntax = SyntaxColors(
        keyword = Color(0xFF79C0FF),
        string = Color(0xFFA5D6A7),
        comment = Color(0xFF7D9399),
        number = Color(0xFFFBBF24),
        type = Color(0xFFD2A8FF),
        annotation = Color(0xFFFFA657),
        tag = Color(0xFF7EE787),
        functionName = Color(0xFFD2A8FF),
        defaultText = Color(0xFFE3ECEE),
    ),
)

val LocalPocketGitColors = staticCompositionLocalOf { LightPocketGitExtraColors }
