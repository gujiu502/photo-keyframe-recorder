package com.eva.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp


val lightScheme = lightColorScheme(
	primary = PrimaryLight,
	onPrimary = OnPrimaryLight,
	primaryContainer = PrimaryContainerLight,
	onPrimaryContainer = OnPrimaryContainerLight,
	inversePrimary = InversePrimaryLight,
	secondary = SecondaryLight,
	onSecondary = OnSecondaryLight,
	secondaryContainer = SecondaryContainerLight,
	onSecondaryContainer = OnSecondaryContainerLight,
	tertiary = TertiaryLight,
	onTertiary = OnTertiaryLight,
	tertiaryContainer = TertiaryContainerLight,
	onTertiaryContainer = OnTertiaryContainerLight,
	background = BackgroundLight,
	onBackground = OnBackgroundLight,
	surface = SurfaceLight,
	onSurface = OnSurfaceLight,
	surfaceVariant = SurfaceVariantLight,
	onSurfaceVariant = OnSurfaceVariantLight,
	surfaceTint = SurfaceTintLight,
	inverseSurface = InverseSurfaceLight,
	inverseOnSurface = InverseOnSurfaceLight,
	error = ErrorLight,
	onError = OnErrorLight,
	errorContainer = ErrorContainerLight,
	onErrorContainer = OnErrorContainerLight,
	outline = OutlineLight,
	outlineVariant = OutlineVariantLight,
	scrim = ScrimLight,
	surfaceBright = SurfaceBrightLight,
	surfaceContainer = SurfaceContainerLight,
	surfaceContainerHigh = SurfaceContainerHighLight,
	surfaceContainerHighest = SurfaceContainerHighestLight,
	surfaceContainerLow = SurfaceContainerLowLight,
	surfaceContainerLowest = SurfaceContainerLowestLight,
	surfaceDim = SurfaceDimLight,
	primaryFixed = PrimaryFixed,
	primaryFixedDim = PrimaryFixedDim,
	onPrimaryFixed = OnPrimaryFixed,
	onPrimaryFixedVariant = OnPrimaryFixedVariant,
	secondaryFixed = SecondaryFixed,
	secondaryFixedDim = SecondaryFixedDim,
	onSecondaryFixed = OnSecondaryFixed,
	onSecondaryFixedVariant = OnSecondaryFixedVariant,
	tertiaryFixed = TertiaryFixed,
	tertiaryFixedDim = TertiaryFixedDim,
	onTertiaryFixed = OnTertiaryFixed,
	onTertiaryFixedVariant = OnTertiaryFixedVariant,
).copy(
	primary = Color(0xFF176758),
	onPrimary = Color.White,
	primaryContainer = Color(0xFFD5F3E9),
	onPrimaryContainer = Color(0xFF0A3028),
	secondary = Color(0xFF375D5A),
	onSecondary = Color.White,
	secondaryContainer = Color(0xFFD5F3E9),
	onSecondaryContainer = Color(0xFF143A37),
	background = Color(0xFFF4F9F8),
	surface = Color(0xFFF4F9F8),
	surfaceContainerLowest = Color(0xFFFFFFFF),
	surfaceContainerLow = Color(0xFFEDF5F3),
	surfaceContainer = Color(0xFFE6EFEE),
	surfaceContainerHigh = Color(0xFFDCE9E7),
	surfaceContainerHighest = Color(0xFFCBDDDC),
	onSurface = Color(0xFF112928),
	onBackground = Color(0xFF112928),
	onSurfaceVariant = Color(0xFF425F60),
	outlineVariant = Color(0xFFAFC8C7),
)

val darkScheme = darkColorScheme(
	primary = PrimaryDark,
	onPrimary = OnPrimaryDark,
	primaryContainer = PrimaryContainerDark,
	onPrimaryContainer = OnPrimaryContainerDark,
	inversePrimary = InversePrimaryDark,
	secondary = SecondaryDark,
	onSecondary = OnSecondaryDark,
	secondaryContainer = SecondaryContainerDark,
	onSecondaryContainer = OnSecondaryContainerDark,
	tertiary = TertiaryDark,
	onTertiary = OnTertiaryDark,
	tertiaryContainer = TertiaryContainerDark,
	onTertiaryContainer = OnTertiaryContainerDark,
	background = BackgroundDark,
	onBackground = OnBackgroundDark,
	surface = SurfaceDark,
	onSurface = OnSurfaceDark,
	surfaceVariant = SurfaceVariantDark,
	onSurfaceVariant = OnSurfaceVariantDark,
	surfaceTint = SurfaceTintDark,
	inverseSurface = InverseSurfaceDark,
	inverseOnSurface = InverseOnSurfaceDark,
	error = ErrorDark,
	onError = OnErrorDark,
	errorContainer = ErrorContainerDark,
	onErrorContainer = OnErrorContainerDark,
	outline = OutlineDark,
	outlineVariant = OutlineVariantDark,
	scrim = ScrimDark,
	surfaceBright = SurfaceBrightDark,
	surfaceContainer = SurfaceContainerDark,
	surfaceContainerHigh = SurfaceContainerHighDark,
	surfaceContainerHighest = SurfaceContainerHighestDark,
	surfaceContainerLow = SurfaceContainerLowDark,
	surfaceContainerLowest = SurfaceContainerLowestDark,
	surfaceDim = SurfaceDimDark,
	primaryFixed = PrimaryFixed,
	primaryFixedDim = PrimaryFixedDim,
	onPrimaryFixed = OnPrimaryFixed,
	onPrimaryFixedVariant = OnPrimaryFixedVariant,
	secondaryFixed = SecondaryFixed,
	secondaryFixedDim = SecondaryFixedDim,
	onSecondaryFixed = OnSecondaryFixed,
	onSecondaryFixedVariant = OnSecondaryFixedVariant,
	tertiaryFixed = TertiaryFixed,
	tertiaryFixedDim = TertiaryFixedDim,
	onTertiaryFixed = OnTertiaryFixed,
	onTertiaryFixedVariant = OnTertiaryFixedVariant,
).copy(
	primary = Color(0xFF75DAC7),
	onPrimary = Color(0xFF09392F),
	primaryContainer = Color(0xFF194D45),
	onPrimaryContainer = Color(0xFFBEF7E8),
	background = Color(0xFF121A25),
	surface = Color(0xFF121A25),
	surfaceContainerLowest = Color(0xFF0D131E),
	surfaceContainerLow = Color(0xFF182433),
	surfaceContainer = Color(0xFF202F40),
	surfaceContainerHigh = Color(0xFF2A3C50),
	onSurface = Color(0xFFEDF5FA),
	onBackground = Color(0xFFEDF5FA),
	onSurfaceVariant = Color(0xFFB9CADB),
	outlineVariant = Color(0xFF4E677F),
)

@Composable
fun RecorderAppTheme(
	darkTheme: Boolean = isSystemInDarkTheme(),
	// Dynamic color is available on Android 12+
	dynamicColor: Boolean = false,
	content: @Composable () -> Unit,
) {
	val context = LocalContext.current

	val colorScheme = when {
		dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
			if (darkTheme) dynamicDarkColorScheme(context)
			else dynamicLightColorScheme(context)
		}

		darkTheme -> darkScheme
		else -> lightScheme
	}

	MaterialTheme(
		colorScheme = colorScheme,
		typography = AppTypography,
		shapes = JournalShapes,
		content = content
	)
}

private val JournalShapes = Shapes(
	small = RoundedCornerShape(8.dp),
	medium = RoundedCornerShape(10.dp),
	large = RoundedCornerShape(16.dp),
	extraLarge = RoundedCornerShape(24.dp),
)
