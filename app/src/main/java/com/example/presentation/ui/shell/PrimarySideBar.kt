package com.example.presentation.ui.shell

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuOpen
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.presentation.ui.navigation.PRIMARY_SIDEBAR_COLLAPSED_WIDTH
import com.example.presentation.ui.navigation.PRIMARY_SIDEBAR_EXPANDED_WIDTH
import com.example.presentation.ui.navigation.TopLevelDestination

/**
 * ============================================================================
 * PrimarySideBar — the docked collapsible side bar (Step 2 + PHASE 4
 * RESPONSIVE: + the full-HIDDEN affordance and the shared drawer rows)
 * ============================================================================
 *
 * D-14 mode 2 (Side Navigation) primary sidebar — and the side
 * presentation of Adaptive Navigation (one shared component, not a
 * second copy). A VERTICAL bar of the five primary destinations with a
 * collapse/expand toggle:
 *
 *  - EXPANDED ([collapsed] = false, width
 *    [ShellGeometry.PRIMARY_SIDEBAR_EXPANDED_WIDTH_DP]dp — 220dp):
 *    icon + label rows.
 *  - COLLAPSED ([collapsed] = true, width
 *    [ShellGeometry.PRIMARY_SIDEBAR_COLLAPSED_WIDTH_DP]dp — 80dp):
 *    icon-only items (the NavigationRail-class footprint).
 *
 * PHASE 4 (workspace geometry): the widths read from [ShellGeometry] — the
 * ONE geometry source the layout resolver's space rule (C = W − P − S ≥ M)
 * uses — so the rendered bar and the resolver's arithmetic can never
 * drift apart.
 *
 * PHASE 4 RESPONSIVE WORKSPACE — the THREE independent states (the
 * mission's §2.1). This component renders the two DOCKED forms; the third
 * state (HIDDEN — zero docked width, recalled through the START-side
 * drawer overlay) is owned by the shell:
 *
 *   - [onToggleCollapsed] — the EXPANDED ⇄ COLLAPSED transition (writes
 *     the STORED preference through the settings lambda).
 *   - [onHide] (NEW) — the full-HIDDEN transition: zero docked width, the
 *     workspace reclaims the bar's full width, and the shell's persistent
 *     recall affordance (TopBar menu button) re-opens the navigation as
 *     the drawer overlay. The hide request is TRANSIENT shell UI state —
 *     it never rewrites the stored collapse preference (§2.3: «إخفاء
 *     إحداهما لا يمسح تفضيلاتها»).
 *
 * A2 semantics (kept): when the resolver FORCES the icon-only form
 * ([collapseControlEnabled] = false), the collapse/expand control renders
 * DISABLED with an honest compact-presentation description instead of a
 * clickable no-op.
 *
 * POSITION (D-14 §0.3 RTL/LTR): the shell places this bar FIRST in its
 * Row — the START edge in BOTH reading directions (right in RTL, left in
 * LTR) via Compose's Start/End layout semantics. No physical
 * Left/Right coordinate is used anywhere.
 *
 * Pure chrome on purpose: selection taps delegate to the caller's
 * [onNavigateToTopLevel] (routed through the single
 * WorkspaceNavigationCoordinator — never a second NavController), and the
 * collapse/hide toggles delegate to the shell. Neither EVER touches the
 * NavHost or the back stack — the workspace content is a layout SIBLING
 * that keeps its composition, its saved state and its ViewModels
 * untouched.
 *
 * The container keeps the historical "main_nav_rail" test tag (the
 * pre-Step-2 shell's rail tag) so the existing shell suite keeps
 * pinning the same chrome semantics across the refactor.
 */
@Composable
fun PrimarySideBar(
    destinations: List<TopLevelDestination>,
    currentRoute: String?,
    collapsed: Boolean,
    onToggleCollapsed: () -> Unit,
    onNavigateToTopLevel: (String) -> Unit,
    labelFor: @Composable (Int) -> String,
    modifier: Modifier = Modifier,
    /**
     * A2: whether the collapse/expand control is ACTIONABLE in this
     * layout (the stored preference is live). False when the resolver
     * forces the icon-only form — the control renders disabled with
     * honest compact-presentation semantics and never fires
     * [onToggleCollapsed] (no artificial preference write).
     */
    collapseControlEnabled: Boolean = true,
    /**
     * PHASE 4 RESPONSIVE: the full-HIDE affordance — hides the docked bar
     * completely (zero reserved width; the drawer overlay takes over as
     * the persistent navigation reachability). The request is transient
     * shell UI state and never writes the stored preferences.
     */
    onHide: () -> Unit = {},
    /** Whether the hide affordance should be offered in this layout. */
    hideControlEnabled: Boolean = true
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = (if (modifier == Modifier) Modifier else modifier)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .testTag("main_nav_rail")
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(
                    if (collapsed) PRIMARY_SIDEBAR_COLLAPSED_WIDTH
                    else PRIMARY_SIDEBAR_EXPANDED_WIDTH
                )
                .animateContentSize()
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // The header controls row: the collapse/expand toggle (A2) and,
            // where the hide affordance is offered, the full-hide button.
            // Both are 48dp IconButtons — the mission's touch-target rule.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(
                    onClick = onToggleCollapsed,
                    enabled = collapseControlEnabled,
                    modifier = Modifier.testTag(
                        if (collapsed) "btn_sidebar_expand" else "btn_sidebar_collapse"
                    )
                ) {
                    Icon(
                        imageVector = if (collapsed) {
                            // The symmetric hamburger — direction-neutral (no
                            // mirroring needed): "tap to reveal the menu".
                            Icons.Default.Menu
                        } else {
                            // The canonical "collapse menu" glyph —
                            // AutoMirrored: flips with the reading direction.
                            Icons.AutoMirrored.Filled.MenuOpen
                        },
                        contentDescription = stringResource(
                            when {
                                // The honest A2 semantics: the control cannot
                                // expand at this width — say what IS true.
                                !collapseControlEnabled -> R.string.sidebar_compact_presentation
                                collapsed -> R.string.sidebar_expand
                                else -> R.string.sidebar_collapse
                            }
                        ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (hideControlEnabled) {
                    IconButton(
                        onClick = onHide,
                        modifier = Modifier.testTag("btn_sidebar_hide")
                    ) {
                        Icon(
                            // The symmetric X glyph — direction-neutral in
                            // BOTH reading directions; the content
                            // description carries the precise action.
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.sidebar_hide),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            destinations.forEach { destination ->
                SideDestination(
                    selected = currentRoute == destination.route,
                    collapsed = collapsed,
                    onClick = { onNavigateToTopLevel(destination.route) },
                    icon = destination.icon,
                    label = labelFor(destination.labelRes),
                    tag = destination.tag
                )
            }
        }
    }
}

/**
 * PHASE 4 RESPONSIVE WORKSPACE — the DRAWER's content list (§2.1): the
 * primary navigation's overlay form for compact SIDE widths and the
 * hidden state's recall surface. Reuses the SAME [TopLevelDestination]
 * taxonomy and the SAME destination rows as the docked bar (one
 * navigation system — never a second mechanism): every tap routes
 * through the caller's [onNavigateToTopLevel], and the SHELL closes the
 * drawer on every selection («يؤدي اختيار وجهة إلى إغلاق القائمة
 * الجانبية تلقائياً»).
 *
 * The label form only — the drawer has no collapsed variant (it occupies
 * zero width when closed; opening it IS the expanded experience). Rows are
 * full-width with >=48dp touch targets.
 *
 * [canDock]: whether a DOCKED form exists at this width (>=600dp). Where
 * it does, the dock affordance ([onDock]) re-anchors the sidebar; where it
 * does not (compact widths), the affordance is simply not offered — an
 * inapplicable option is never shown (D-14 §0.2's rule).
 */
@Composable
fun PrimaryNavDrawerContent(
    destinations: List<TopLevelDestination>,
    currentRoute: String?,
    onNavigateToTopLevel: (String) -> Unit,
    onDock: () -> Unit,
    labelFor: @Composable (Int) -> String,
    modifier: Modifier = Modifier,
    canDock: Boolean = true
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        if (canDock) {
            IconButton(
                onClick = onDock,
                modifier = Modifier
                    .padding(start = 4.dp)
                    .testTag("btn_sidebar_dock")
            ) {
                Icon(
                    // The dock glyph: the bar anchors back to its docked
                    // form. AutoMirrored (flips with the reading direction).
                    imageVector = Icons.AutoMirrored.Filled.MenuOpen,
                    contentDescription = stringResource(R.string.sidebar_drawer_dock),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
        destinations.forEach { destination ->
            DrawerDestination(
                selected = currentRoute == destination.route,
                onClick = { onNavigateToTopLevel(destination.route) },
                icon = destination.icon,
                label = labelFor(destination.labelRes),
                tag = destination.tag
            )
        }
    }
}

/** One drawer destination row — full-width label form, >=48dp touch target. */
@Composable
private fun DrawerDestination(
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector,
    label: String,
    tag: String
) {
    val selectedColor = MaterialTheme.colorScheme.secondaryContainer
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .height(52.dp)
            .background(
                color = if (selected) selectedColor else androidx.compose.ui.graphics.Color.Transparent,
                shape = RoundedCornerShape(26.dp)
            )
            .testTag(tag)
            .clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp)
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** One primary destination row — label form (expanded) or icon-only (collapsed). */
@Composable
private fun SideDestination(
    selected: Boolean,
    collapsed: Boolean,
    onClick: () -> Unit,
    icon: ImageVector,
    label: String,
    tag: String
) {
    val selectedColor = MaterialTheme.colorScheme.secondaryContainer
    val content: @Composable () -> Unit = if (collapsed) {
        {
            Box(
                modifier = Modifier
                    .size(width = 64.dp, height = 48.dp)
                    .background(
                        color = if (selected) selectedColor else androidx.compose.ui.graphics.Color.Transparent,
                        shape = RoundedCornerShape(24.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = label,
                    tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    } else {
        {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(horizontal = 10.dp)
                    .size(width = 200.dp, height = 48.dp)
                    .background(
                        color = if (selected) selectedColor else androidx.compose.ui.graphics.Color.Transparent,
                        shape = RoundedCornerShape(24.dp)
                    )
                    .padding(horizontal = 12.dp)
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    Box(
        modifier = Modifier
            .padding(vertical = 2.dp)
            .testTag(tag)
            .clickable(onClick = onClick)
    ) {
        content()
    }
}
