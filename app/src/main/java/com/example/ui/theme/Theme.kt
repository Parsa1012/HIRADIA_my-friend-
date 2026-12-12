package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.localization.AppStrings
import com.example.localization.LocalAppStrings
import com.example.localization.UiLanguage
import com.example.localization.stringsFor

private val HiradiaLightColorScheme = lightColorScheme(
    primary = BotanicalGreen900,
    onPrimary = Color.White,
    primaryContainer = BotanicalSageTint,
    onPrimaryContainer = BotanicalGreen900,
    secondary = AntiqueGoldDark,
    onSecondary = Color.White,
    secondaryContainer = AntiqueGoldContainer,
    onSecondaryContainer = ForestInk,
    tertiary = BotanicalGreen700,
    onTertiary = Color.White,
    background = WarmBeige,
    onBackground = ForestInk,
    surface = WarmIvory,
    onSurface = ForestInk,
    surfaceVariant = WarmSandCard,
    onSurfaceVariant = MutedBotanicalInk,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = WarmIvory,
    surfaceContainer = WarmSandElevated,
    surfaceContainerHigh = WarmSandCard,
    outline = WarmBorder,
    outlineVariant = WarmBorder.copy(alpha = 0.55f),
    error = ScientificError,
    onError = Color.White,
    errorContainer = ScientificErrorBg,
    onErrorContainer = ScientificError
)

private val HiradiaDarkColorScheme = darkColorScheme(
    primary = BotanicalMintGlow,
    onPrimary = DarkBotanicalBg,
    primaryContainer = BotanicalGreen800,
    onPrimaryContainer = DarkCreamInk,
    secondary = AntiqueGold,
    onSecondary = DarkBotanicalBg,
    secondaryContainer = Color(0xFF3E3219),
    onSecondaryContainer = AntiqueGoldContainer,
    tertiary = BotanicalGreen500,
    onTertiary = Color.White,
    background = DarkBotanicalBg,
    onBackground = DarkCreamInk,
    surface = DarkBotanicalSurface,
    onSurface = DarkCreamInk,
    surfaceVariant = DarkBotanicalCard,
    onSurfaceVariant = DarkSageInk,
    surfaceContainerLowest = DarkBotanicalBg,
    surfaceContainerLow = DarkBotanicalSurface,
    surfaceContainer = DarkBotanicalCard,
    surfaceContainerHigh = DarkBotanicalElevated,
    outline = DarkBotanicalBorder,
    outlineVariant = DarkBotanicalBorder.copy(alpha = 0.55f),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC)
)

val HiradiaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun HiradiaTheme(
    language: UiLanguage = UiLanguage.FA,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) HiradiaDarkColorScheme else HiradiaLightColorScheme
    val layoutDirection = if (language == UiLanguage.FA) LayoutDirection.Rtl else LayoutDirection.Ltr
    val strings: AppStrings = stringsFor(language)

    CompositionLocalProvider(
        LocalLayoutDirection provides layoutDirection,
        LocalAppStrings provides strings
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = buildHiradiaTypography(isPersian = language == UiLanguage.FA),
            shapes = HiradiaShapes,
            content = content
        )
    }
}
