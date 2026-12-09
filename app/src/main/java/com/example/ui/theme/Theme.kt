package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LightMonochromeScheme = lightColorScheme(
    primary = ObsidianInk,
    onPrimary = ChalkBackground,
    primaryContainer = GraphiteTintSurfaceVariant,
    onPrimaryContainer = ObsidianInk,
    secondary = MutedSlate,
    onSecondary = PurePaperSurface,
    secondaryContainer = GraphiteTintSurfaceVariant,
    onSecondaryContainer = ObsidianInk,
    tertiary = ObsidianInk,
    onTertiary = PurePaperSurface,
    background = ChalkBackground,
    onBackground = ObsidianInk,
    surface = PurePaperSurface,
    onSurface = ObsidianInk,
    surfaceVariant = GraphiteTintSurfaceVariant,
    onSurfaceVariant = MutedSlate,
    outline = ActiveHairlineLight,
    outlineVariant = GridDividerLight,
    error = SignalVermilion,
    onError = PurePaperSurface,
    errorContainer = SignalVermilionContainerLight,
    onErrorContainer = SignalVermilion
)

private val DarkMonochromeScheme = darkColorScheme(
    primary = PureChalkInk,
    onPrimary = VoidBackground,
    primaryContainer = ElevatedSlateVariant,
    onPrimaryContainer = PureChalkInk,
    secondary = SilverGrey,
    onSecondary = VoidBackground,
    secondaryContainer = ElevatedSlateVariant,
    onSecondaryContainer = PureChalkInk,
    tertiary = PureChalkInk,
    onTertiary = VoidBackground,
    background = VoidBackground,
    onBackground = PureChalkInk,
    surface = CarbonSurface,
    onSurface = PureChalkInk,
    surfaceVariant = ElevatedSlateVariant,
    onSurfaceVariant = SilverGrey,
    outline = ActiveHairlineDark,
    outlineVariant = GridDividerDark,
    error = SignalVermilion,
    onError = PureChalkInk,
    errorContainer = SignalVermilionContainerDark,
    onErrorContainer = PureChalkInk
)

val LangChatShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

@Composable
fun LangChatTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkMonochromeScheme else LightMonochromeScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = LangChatTypography,
        shapes = LangChatShapes,
        content = content
    )
}
