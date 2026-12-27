package com.turbo.download.ui.adaptive

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class TurboWindowWidthClass {
    /** Compact phones (< 600dp) */
    COMPACT,
    /** Foldables, 7-8" tablets, and landscape phones (600dp..839dp) */
    MEDIUM,
    /** 10" tablets and large foldables (840dp..1199dp) */
    EXPANDED,
    /** 12"+ tablets and desktop/ChromeOS windows (>= 1200dp) */
    LARGE_TABLET
}

enum class TurboNavigationType {
    BOTTOM_BAR,
    NAVIGATION_RAIL,
    PERMANENT_SIDEBAR
}

@Immutable
data class TurboAdaptiveSpec(
    val widthDp: Int,
    val heightDp: Int,
    val widthClass: TurboWindowWidthClass,
    val navigationType: TurboNavigationType,
    val isLandscape: Boolean,
    val horizontalPadding: Dp,
    val itemSpacing: Dp,
    val downloadGridColumns: Int,
    val mediaColumns: Int,
    val fileGridColumns: Int,
    val settingsColumns: Int,
    val maxContentWidth: Dp,
    val useBottomSheetForAddUrl: Boolean,
    val showFloatingAddUrlFab: Boolean,
    val showHeaderAddUrlButton: Boolean,
    val useScrollableCategoryTabs: Boolean
) {
    val isCompactPhone: Boolean
        get() = widthClass == TurboWindowWidthClass.COMPACT

    val isTabletOrFoldable: Boolean
        get() = widthClass != TurboWindowWidthClass.COMPACT
}

object AdaptiveLayoutCalculator {

    fun calculate(widthDp: Int, heightDp: Int): TurboAdaptiveSpec {
        val safeW = widthDp.coerceAtLeast(320)
        val safeH = heightDp.coerceAtLeast(320)
        val isLandscape = safeW > safeH

        val widthClass = when {
            safeW < 600 -> TurboWindowWidthClass.COMPACT
            safeW < 840 -> TurboWindowWidthClass.MEDIUM
            safeW < 1200 -> TurboWindowWidthClass.EXPANDED
            else -> TurboWindowWidthClass.LARGE_TABLET
        }

        val navigationType = when (widthClass) {
            TurboWindowWidthClass.COMPACT -> TurboNavigationType.BOTTOM_BAR
            TurboWindowWidthClass.MEDIUM -> TurboNavigationType.NAVIGATION_RAIL
            TurboWindowWidthClass.EXPANDED,
            TurboWindowWidthClass.LARGE_TABLET -> TurboNavigationType.PERMANENT_SIDEBAR
        }

        val horizontalPadding = when (widthClass) {
            TurboWindowWidthClass.COMPACT -> if (safeW < 360) 12.dp else 16.dp
            TurboWindowWidthClass.MEDIUM -> 20.dp
            TurboWindowWidthClass.EXPANDED -> 24.dp
            TurboWindowWidthClass.LARGE_TABLET -> 28.dp
        }

        val itemSpacing = when (widthClass) {
            TurboWindowWidthClass.COMPACT -> 12.dp
            TurboWindowWidthClass.MEDIUM -> 14.dp
            else -> 16.dp
        }

        val downloadGridColumns = when (widthClass) {
            TurboWindowWidthClass.COMPACT -> 1
            TurboWindowWidthClass.MEDIUM -> if (safeW >= 720) 2 else 1
            TurboWindowWidthClass.EXPANDED -> 2
            TurboWindowWidthClass.LARGE_TABLET -> 3
        }

        val mediaColumns = when (widthClass) {
            TurboWindowWidthClass.COMPACT -> 1
            TurboWindowWidthClass.MEDIUM,
            TurboWindowWidthClass.EXPANDED -> 2
            TurboWindowWidthClass.LARGE_TABLET -> 2
        }

        val fileGridColumns = when (widthClass) {
            TurboWindowWidthClass.COMPACT -> if (safeW < 360) 1 else 2
            TurboWindowWidthClass.MEDIUM -> 3
            TurboWindowWidthClass.EXPANDED -> 4
            TurboWindowWidthClass.LARGE_TABLET -> 5
        }

        val settingsColumns = when (widthClass) {
            TurboWindowWidthClass.COMPACT,
            TurboWindowWidthClass.MEDIUM -> 1
            TurboWindowWidthClass.EXPANDED,
            TurboWindowWidthClass.LARGE_TABLET -> 2
        }

        val maxContentWidth = when (widthClass) {
            TurboWindowWidthClass.COMPACT -> 600.dp
            TurboWindowWidthClass.MEDIUM -> 880.dp
            TurboWindowWidthClass.EXPANDED -> 1120.dp
            TurboWindowWidthClass.LARGE_TABLET -> 1360.dp
        }

        // Single primary Add URL CTA rule:
        // Compact phone -> Extended FAB only (no competing top header button)
        // Foldable / Tablet -> Header toolbar Add URL button only (no floating FAB)
        val useCompactAddFab = widthClass == TurboWindowWidthClass.COMPACT

        return TurboAdaptiveSpec(
            widthDp = safeW,
            heightDp = safeH,
            widthClass = widthClass,
            navigationType = navigationType,
            isLandscape = isLandscape,
            horizontalPadding = horizontalPadding,
            itemSpacing = itemSpacing,
            downloadGridColumns = downloadGridColumns,
            mediaColumns = mediaColumns,
            fileGridColumns = fileGridColumns,
            settingsColumns = settingsColumns,
            maxContentWidth = maxContentWidth,
            useBottomSheetForAddUrl = widthClass == TurboWindowWidthClass.COMPACT,
            showFloatingAddUrlFab = useCompactAddFab,
            showHeaderAddUrlButton = !useCompactAddFab,
            useScrollableCategoryTabs = widthClass == TurboWindowWidthClass.COMPACT
        )
    }
}

val LocalTurboAdaptiveSpec = staticCompositionLocalOf {
    AdaptiveLayoutCalculator.calculate(widthDp = 412, heightDp = 915)
}

@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            scale == 0f
        }.getOrDefault(false)
    }
}
