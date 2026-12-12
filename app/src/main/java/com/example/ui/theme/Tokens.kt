package com.example.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * ============================================================================
 * WorkspaceSpacing / WorkspaceSizes / WorkspaceElevation — the dimension
 * TOKENS of the smart-workspace design system
 * (Phase 3 — Design & Language Foundations, D-16 / OD-06)
 * ============================================================================
 *
 * THE MEASURED BASE: these tokens do NOT invent a new scale — they NAME the
 * values the codebase already uses, so later phases (4-7) adopt ONE
 * vocabulary instead of re-founding it. Measured across presentation/ui at
 * Phase 3 start (`rg -o '(\d+)\.dp'` over the screens/shell/components):
 *
 *   16dp x245 (content padding) · 6dp x228 (tight gaps) · 8dp x205 ·
 *   12dp x168 · 4dp x164 · 10dp x136 · 14dp x107 (row gaps) ·
 *   2dp x85 (hairlines) · 18dp x55 · 24dp x20 · 32dp x7
 *
 * RULE OF USE (binding for NEW surfaces in this phase and later phases):
 * a new composable reads its spacing/size/elevation from HERE instead of
 * writing a bare `.dp` literal. EXISTING screens are NOT mass-rewritten in
 * Phase 3 (a sweep with no functional benefit is exactly the "wide rewrite"
 * the phase order prohibits); they migrate opportunistically when a screen
 * is otherwise touched by its extraction wave.
 *
 * The scale is deliberately NOT a rigid 4dp grid: the codebase's real
 * rhythm is 2/4/6/8/10/12/14/16 — the tokens encode THAT rhythm (the spec's
 * "4dp unified scale" is honored as the minimum step for NEW gap values,
 * while the established in-between values stay first-class).
 */
object WorkspaceSpacing {
    /** Hairline separators and the tightest icon nudges. */
    val hairline: Dp = 2.dp

    /** The smallest grid step (4dp grid base). */
    val xs: Dp = 4.dp

    /** Tight inner gaps inside cards/chips (the 6dp workhorse). */
    val sm: Dp = 6.dp

    /** Icon-to-label padding, compact list rows. */
    val md: Dp = 8.dp

    /** The 10dp mid-gap used across dense data surfaces. */
    val mdPlus: Dp = 10.dp

    /** List-row gaps, section-internal separation. */
    val lg: Dp = 12.dp

    /** The 14dp row gap of the dense card grids. */
    val lgPlus: Dp = 14.dp

    /** Standard screen/content padding (the single most used value). */
    val xl: Dp = 16.dp

    /** Card-group separation, breathing room around emphasized rows. */
    val xxl: Dp = 20.dp

    /** The 24dp section separation on dashboard-like surfaces. */
    val xxxl: Dp = 24.dp

    /** Hero separations / empty-state breathing room. */
    val huge: Dp = 32.dp
}

/**
 * Semantic SIZES for recurring controls and glyphs — the measured icon set
 * (16/18/14 dominate: `.size(N.dp)` census at Phase 3 start). Component
 * sizes (button height 48dp, etc.) come from Material3 defaults and stay
 * there — these tokens cover only the app-specific recurring sizes.
 */
object WorkspaceSizes {
    /** Small inline status glyphs. */
    val iconXs: Dp = 14.dp

    /** Standard inline icons inside rows and labels. */
    val iconSm: Dp = 16.dp

    /** Emphasized inline icons, leading row icons. */
    val iconMd: Dp = 18.dp

    /** Standalone action icons, empty-state glyphs. */
    val iconLg: Dp = 24.dp

    /** Touch-target minimum for bare icon buttons (48dp Material rule). */
    val touchTarget: Dp = 48.dp
}

/**
 * Elevation tokens — the app's identity is FLAT slate surfaces (measured:
 * elevations of 1/2/4/8dp occur a handful of times only), so the scale is
 * small on purpose. Surfaces earn depth through the color scheme, not
 * shadows.
 */
object WorkspaceElevation {
    /** Nearly-flat cards/separators. */
    val flat: Dp = 1.dp

    /** Raised cards, pinned bars. */
    val raised: Dp = 2.dp

    /** Dialogs/sheets. */
    val overlay: Dp = 8.dp
}
