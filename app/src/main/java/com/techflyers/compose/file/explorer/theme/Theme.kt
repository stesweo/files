package com.techflyers.compose.file.explorer.theme

import android.app.Activity
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import com.techflyers.compose.file.explorer.R

/** SF Pro Display: medium for text, bold for headings, as in the other apps. */
private val SfPro = FontFamily(
    Font(R.font.sf_medium, FontWeight.Normal),
    Font(R.font.sf_medium, FontWeight.Medium),
    Font(R.font.sf_bold, FontWeight.SemiBold),
    Font(R.font.sf_bold, FontWeight.Bold),
)

private fun TextStyle.sf() = copy(fontFamily = SfPro)

private val SfTypography = Typography().run {
    copy(
        displayLarge = displayLarge.sf(), displayMedium = displayMedium.sf(), displaySmall = displaySmall.sf(),
        headlineLarge = headlineLarge.sf(), headlineMedium = headlineMedium.sf(), headlineSmall = headlineSmall.sf(),
        titleLarge = titleLarge.sf(), titleMedium = titleMedium.sf(), titleSmall = titleSmall.sf(),
        bodyLarge = bodyLarge.sf(), bodyMedium = bodyMedium.sf(), bodySmall = bodySmall.sf(),
        labelLarge = labelLarge.sf(), labelMedium = labelMedium.sf(), labelSmall = labelSmall.sf(),
    )
}

/** Prism is laid out for wider phones; this shrinks it a little to suit a 320dp-wide one. */
private const val SCALE = 0.85f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileExplorerTheme(
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            (view.context as? Activity)?.window?.let {
                WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = false
            }
        }
    }

    val real = context.resources.displayMetrics
    val density = if (real.widthPixels.coerceAtMost(real.heightPixels) <= 480) {
        Density(real.density * SCALE, LocalDensity.current.fontScale)
    } else {
        LocalDensity.current
    }

    MaterialTheme(
        colorScheme = appColorScheme(context, true),
        typography = SfTypography
    ) {
        CompositionLocalProvider(
            LocalDensity provides density,
            // Whatever the D-pad is on gets a solid grey fill instead of a faint tint.
            LocalRippleConfiguration provides RippleConfiguration(
                color = Color.White,
                rippleAlpha = RippleAlpha(
                    draggedAlpha = 0.16f,
                    focusedAlpha = 0.24f,
                    hoveredAlpha = 0.08f,
                    pressedAlpha = 0.20f
                )
            ),
            content = content
        )
    }
}
