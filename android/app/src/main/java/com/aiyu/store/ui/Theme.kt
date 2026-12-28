package com.aiyu.store.ui

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.core.graphics.toColorInt
import com.aiyu.store.R
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.rememberDynamicColorScheme

private fun mona(width: Float) = FontFamily(
    listOf(400, 500, 600, 700, 800).map {
        Font(R.font.mona_sans, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it), FontVariation.width(width)))
    },
)

private val Text = mona(100f)
/** Headlines run wide, as on the web. */
private val Wide = mona(116f)

private fun TextStyle.text() = copy(fontFamily = Text, letterSpacing = 0.em)
private fun TextStyle.wide(weight: FontWeight) = copy(fontFamily = Wide, fontWeight = weight, letterSpacing = (-0.025).em)

private val StoreType = Typography().run {
    copy(
        displayLarge = displayLarge.wide(FontWeight.Bold), displayMedium = displayMedium.wide(FontWeight.Bold), displaySmall = displaySmall.wide(FontWeight.Bold),
        headlineLarge = headlineLarge.wide(FontWeight.Bold), headlineMedium = headlineMedium.wide(FontWeight.Bold), headlineSmall = headlineSmall.wide(FontWeight.Bold),
        titleLarge = titleLarge.wide(FontWeight.SemiBold), titleMedium = titleMedium.text().copy(fontWeight = FontWeight.SemiBold), titleSmall = titleSmall.text().copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.text(), bodyMedium = bodyMedium.text(), bodySmall = bodySmall.text(),
        labelLarge = labelLarge.text().copy(fontWeight = FontWeight.SemiBold), labelMedium = labelMedium.text(), labelSmall = labelSmall.text(),
    )
}

/** The green of the mark, for devices without colours of their own. */
private val Seed = Color(0xFF2E9E63)

@Composable
fun StoreTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> rememberDynamicColorScheme(Seed, isDark = dark, style = PaletteStyle.TonalSpot)
        dark -> dynamicDarkColorScheme(context)
        else -> dynamicLightColorScheme(context)
    }
    MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), typography = StoreType, content = content)
}

/** Everything inside takes the colour of an app's icon. */
@Composable
fun AppTheme(color: String?, content: @Composable () -> Unit) {
    val seed = remember(color) { color?.let { runCatching { Color(it.toColorInt()) }.getOrNull() } }
    if (seed == null) return content()
    MaterialTheme(colorScheme = rememberDynamicColorScheme(seed, isDark = isSystemInDarkTheme(), style = PaletteStyle.TonalSpot, specVersion = ColorSpec.SpecVersion.SPEC_2021), content = content)
}

/** Animations are switched off in the system. Compose then jumps to the end; endless ones must ask. */
@Composable
fun rememberStillness(): Boolean {
    val context = LocalContext.current
    return remember(context) { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}
