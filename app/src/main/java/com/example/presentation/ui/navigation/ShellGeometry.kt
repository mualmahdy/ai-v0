package com.example.presentation.ui.navigation

import androidx.compose.ui.unit.dp
import com.example.presentation.ui.navigation.NavWidthClass.COMPACT
import com.example.presentation.ui.navigation.NavWidthClass.EXPANDED
import com.example.presentation.ui.navigation.NavWidthClass.MEDIUM

/**
 * ============================================================================
 * ShellGeometry — the PHASE 4 geometry contract (ONE dimension source)
 * ============================================================================
 *
 * The ACTUAL widths of the shell's chrome components (the same numbers
 * `PrimarySideBar` and `SecondaryPanel` render — they read THESE
 * constants, so the resolver's arithmetic and the rendered chrome can
 * never drift apart) plus the approved per-width-class minimum content
 * width M. Everything the Phase 4 space equation
 *
 *   C = W - P - S >= M
 *
 * needs lives HERE and only here — never duplicated as literals inside
 * the resolver, the components or the tests (the Phase 4 execution
 * contract §3: «يجب أن تعتمد الاختبارات على أبعاد المكونات الفعلية،
 * لا على أرقام افتراضية غير متوافقة معها»).
 *
 * Baseline (§3 of the contract — part of the acceptance contract; do NOT
 * change without the project owner and evidence, per §3's change rule):
 *
 *   PrimarySideBar  | expanded 220dp | collapsed 80dp
 *   SecondaryPanel | expanded 264dp | collapsed 56dp
 *   Minimum content M | COMPACT 240dp | MEDIUM 320dp | EXPANDED 360dp
 *
 * Pure Kotlin constants on purpose: the arithmetic is JVM-unit-testable
 * without composition.
 */
object ShellGeometry {

    /** [PrimarySideBar]'s width in the label form (icon + label rows). */
    const val PRIMARY_SIDEBAR_EXPANDED_WIDTH_DP = 220

    /** [PrimarySideBar]'s width in the icon-only (rail-class) form. */
    const val PRIMARY_SIDEBAR_COLLAPSED_WIDTH_DP = 80

    /** [SecondaryPanel]'s width in its expanded contextual form. */
    const val SECONDARY_PANEL_EXPANDED_WIDTH_DP = 264

    /** [SecondaryPanel]'s width in its collapsed icon-strip form. */
    const val SECONDARY_PANEL_COLLAPSED_WIDTH_DP = 56

    /**
     * The minimum content width M the WORKSPACE must keep when BOTH the
     * primary side bar and the secondary panel render side-by-side
     * (§3's per-width-class floor — the acceptance contract's part).
     */
    fun minimumContentWidthDp(widthClass: NavWidthClass): Int = when (widthClass) {
        COMPACT -> 240
        MEDIUM -> 320
        EXPANDED -> 360
    }

    /** The width P the primary side bar occupies in THIS layout. */
    fun primarySidebarWidthDp(collapsed: Boolean): Int =
        if (collapsed) PRIMARY_SIDEBAR_COLLAPSED_WIDTH_DP else PRIMARY_SIDEBAR_EXPANDED_WIDTH_DP

    /** The width S the secondary panel requires in ITS stored form. */
    fun secondaryPanelWidthDp(collapsed: Boolean): Int =
        if (collapsed) SECONDARY_PANEL_COLLAPSED_WIDTH_DP else SECONDARY_PANEL_EXPANDED_WIDTH_DP

    /**
     * THE space rule (§4): the secondary panel may render only when the
     * content width left for the workspace is at least M. Pure arithmetic
     * on purpose — one decision input, no Composables, no settings
     * mutation (the caller owns W; the resolver owns this call).
     */
    fun secondaryPanelFitsSpace(
        availableWidthDp: Int,
        primarySidebarWidthDp: Int,
        secondaryPanelWidthDp: Int,
        widthClass: NavWidthClass
    ): Boolean {
        val contentWidthDp = availableWidthDp - primarySidebarWidthDp - secondaryPanelWidthDp
        return contentWidthDp >= minimumContentWidthDp(widthClass)
    }

    // ==================================================================
    // PHASE 4 — RESPONSIVE WORKSPACE (drawer / overlay proportions)
    // ==================================================================
    // The docked widths above are the FIXED forms (the acceptance
    // contract's numbers). The drawer and the end-side overlay are NOT
    // docked chrome: they float ABOVE the workspace and take ZERO
    // permanent width. Their widths are therefore PROPORTIONAL to the
    // space the shell actually has (the mission's rule: «يجب ألا تمنع
    // إضافة سلوك Drawer وOverlay من استخدام أبعاد متناسقة مع المساحة
    // المتاحة») — never a fixed 220/264dp forced onto a 320dp phone.
    // Pure arithmetic on purpose: JVM-unit-testable without composition.

    /** The overlay layer may claim at most this fraction of the shell width. */
    private const val OVERLAY_WIDTH_FRACTION_PERCENT = 85

    /**
     * The primary navigation DRAWER's width: the expanded label form's
     * 220dp, capped by 85% of the shell's actual width — the drawer on a
     * 320dp phone is 220dp (68%), on a 240dp SIDE-compact shell 204dp,
     * and it never exceeds the form it would dock as.
     */
    fun primaryDrawerWidthDp(availableWidthDp: Int): Int =
        PRIMARY_SIDEBAR_EXPANDED_WIDTH_DP.coerceAtMost(
            availableWidthDp * OVERLAY_WIDTH_FRACTION_PERCENT / 100
        )

    /**
     * The SECONDARY panel's overlay width: its expanded 264dp form capped
     * by 85% of the shell's actual width (248dp on a 292dp SIDE-compact
     * shell — the workspace keeps 15% visible context instead of being
     * fully covered).
     */
    fun secondaryOverlayWidthDp(availableWidthDp: Int): Int =
        SECONDARY_PANEL_EXPANDED_WIDTH_DP.coerceAtMost(
            availableWidthDp * OVERLAY_WIDTH_FRACTION_PERCENT / 100
        )
}

/** The Compose-facing twins (derived from the one Int source of truth). */
val PRIMARY_SIDEBAR_EXPANDED_WIDTH = ShellGeometry.PRIMARY_SIDEBAR_EXPANDED_WIDTH_DP.dp
val PRIMARY_SIDEBAR_COLLAPSED_WIDTH = ShellGeometry.PRIMARY_SIDEBAR_COLLAPSED_WIDTH_DP.dp
val SECONDARY_PANEL_EXPANDED_WIDTH = ShellGeometry.SECONDARY_PANEL_EXPANDED_WIDTH_DP.dp
val SECONDARY_PANEL_COLLAPSED_WIDTH = ShellGeometry.SECONDARY_PANEL_COLLAPSED_WIDTH_DP.dp
