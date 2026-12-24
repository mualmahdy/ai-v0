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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuOpen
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.presentation.ui.navigation.PRIMARY_SIDEBAR_COLLAPSED_WIDTH
import com.example.presentation.ui.navigation.PRIMARY_SIDEBAR_EXPANDED_WIDTH
import com.example.presentation.ui.navigation.TopLevelDestination

/**
 * ============================================================================
 * PrimarySideBar — the collapsible/expandable primary side bar (Step 2)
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
 * FINAL STABILIZATION (A2 — no misleading expand action): when the
 * resolver FORCES the icon-only form ([collapseControlEnabled] = false —
 * SIDE below 600dp, or Adaptive's rail presentation), the collapse/
 * expand control renders DISABLED with an honest compact-presentation
 * content description instead of a clickable control that changes the
 * stored preference but cannot change the visual state. The stored
 * preference is therefore never rewritten by a no-op action, and the
 * bar remains fully usable for navigation in its compact form.
 *
 * POSITION (D-14 §0.3 RTL/LTR): the shell places this bar FIRST in its
 * Row — the START edge in BOTH reading directions (right in RTL, left in
 * LTR) via Compose's Start/End layout semantics. No physical
 * Left/Right coordinate is used anywhere; the position flips with
 * [androidx.compose.ui.platform.LocalLayoutDirection] automatically.
 *
 * Pure chrome on purpose: selection taps delegate to the caller's
 * [onNavigateToTopLevel] (routed through the single
 * WorkspaceNavigationCoordinator — never a second NavController), and
 * the collapse toggle delegates to [onToggleCollapsed] (the shell
 * persists the preference through the NavigationSettings store).
 * Collapsing/expanding NEVER touches the NavHost or the back stack —
 * the workspace content is a layout SIBLING that keeps its composition,
 * its saved state and its ViewModels untouched.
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
    collapseControlEnabled: Boolean = true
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
            // The collapse/expand toggle — the affordance D-14 mode 2
            // requires («يدعم الطي والتوسيع"). AutoMirrored glyphs flip
            // with the reading direction; the tags are stable for tests.
            // A2: DISABLED (never removed) when this layout forces the
            // icon-only form — a visible-but-disabled control with an
            // honest compact-presentation description, not a clickable
            // no-op. IconButton merges its disabled state into the
            // semantics node, so `assertIsNotEnabled` pins it in tests.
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
