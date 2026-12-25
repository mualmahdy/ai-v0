package com.example.presentation.ui.shell

import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuOpen
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.presentation.ui.navigation.SECONDARY_PANEL_COLLAPSED_WIDTH
import com.example.presentation.ui.navigation.SECONDARY_PANEL_EXPANDED_WIDTH

/**
 * ============================================================================
 * SecondaryPanel — the OPTIONAL contextual side panel (Step 2 + PHASE 4
 * RESPONSIVE: + the full-HIDDEN affordance and the overlay form)
 * ============================================================================
 *
 * D-14 mode 2's optional Secondary Sidebar (and the wide-width panel of
 * Adaptive Navigation — ONE shared component, one shared enable
 * preference). It is a CONTEXTUAL SURFACE, never an independent
 * navigation system:
 *
 *  - **Contextual Section** — real facts of the CURRENT screen context:
 *    the active destination, workspace and project (the same honest
 *    sources the TopBar composes on). Content follows the screen; it
 *    contains no navigation affordances of its own.
 *  - **Pinned Items / Tools** — **DEFERRED product capability (Workstream
 *    B audit, final stabilization): the panel ships the section with its
 *    honest empty state, and pin/unpin management is explicitly NOT
 *    implemented.** No approved pinnable-entity registry or pin
 *    persistence contract exists; NOTHING is fabricated. See the
 *    Step 2 report.
 *
 * PHASE 4 RESPONSIVE WORKSPACE — the four states (the mission's §2.2):
 *
 *   - DOCKED EXPANDED (264dp) / DOCKED COLLAPSED (56dp) — rendered here
 *     through [collapsed] + [onToggleCollapsed] (the STORED preference,
 *     independent of everything else);
 *   - HIDDEN — zero reserved width. The user's hide request is TRANSIENT
 *     shell state ([onHide] never writes a preference); the shell's
 *     persistent TopBar affordance recalls the panel.
 *   - OVERLAY — when the space rule (or the width policy) keeps the panel
 *     from docking, the SHELL invokes this same component as an END-side
 *     overlay layer with [width] = the proportional overlay width from
 *    [ShellGeometry] — zero workspace width is consumed («لا تقتطع
 *     مساحة مساحة العمل عند استخدامها كـOverlay») and the layer opens
 *     ONLY on the user's request («لا تظهر تلقائياً فوق محتوى المستخدم
 *     دون طلبه»).
 *
 * INDEPENDENT collapse ([collapsed] + [onToggleCollapsed]): the panel
 * narrows to an icon strip — its own state, independent of the primary
 * side bar's. Collapsing/expanding (or the shell showing/hiding the
 * panel entirely) NEVER touches the NavHost, the back stack or the
 * workspace content's composition — the panel is a layout SIBLING, so
 * the current screen keeps its state by construction.
 *
 * PHASE 4 (workspace geometry): the DOCKED widths read from
 * [ShellGeometry] — the ONE geometry source the layout resolver's space
 * rule (C = W − P − S ≥ M) uses. When the rule fails at the current
 * width the shell does not compose the docked panel at all (its full
 * width returns to the workspace and the stored preferences are never
 * rewritten — §7 of the contract).
 *
 * POSITION (D-14 §0.3): the shell places this panel LAST in its Row —
 * the END edge in both reading directions (left in RTL, right in LTR)
 * through Start/End layout semantics; no physical coordinates. The
 * overlay form anchors to the same END edge.
 */
@Composable
fun SecondaryPanel(
    collapsed: Boolean,
    onToggleCollapsed: () -> Unit,
    /** The current destination's display label (the contextual section's head). */
    currentDestinationLabel: String,
    /** The ACTIVE workspace's real name (the TopBar's own source). */
    workspaceName: String,
    /** The ACTIVE project's real name, or null when none is bound. */
    projectName: String?,
    modifier: Modifier = Modifier,
    /**
     * PHASE 4 RESPONSIVE: the user's full-HIDE request — the panel stops
     * consuming ANY width (the workspace reclaims it entirely). The
     * request is transient shell UI state; the stored enable/collapse
     * preferences are never touched by it.
     */
    onHide: () -> Unit = {},
    /** Whether the hide affordance is offered (docked form renders it). */
    hideControlEnabled: Boolean = true,
    /**
     * The panel's rendered width. Defaults to the DOCKED form's width from
     * [ShellGeometry]; the OVERLAY form passes the proportional overlay
     * width (the mission's rule: «أبعاد متناسقة مع المساحة المتاحة»).
     */
    width: Dp? = null,
    /** The panel tag — the docked form keeps the historical tag. */
    panelTag: String = "secondary_panel"
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = (if (modifier == Modifier) Modifier else modifier)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .testTag(panelTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(
                    width
                        ?: if (collapsed) SECONDARY_PANEL_COLLAPSED_WIDTH
                        else SECONDARY_PANEL_EXPANDED_WIDTH
                )
                .animateContentSize()
                .padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // The panel's OWN independent collapse/expand toggle — and the
            // full-HIDE affordance beside it (PHASE 4 RESPONSIVE). Both are
            // 48dp IconButtons (the mission's touch-target rule).
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onToggleCollapsed,
                    modifier = Modifier.testTag(
                        if (collapsed) "btn_secondary_expand" else "btn_secondary_collapse"
                    )
                ) {
                    Icon(
                        imageVector = if (collapsed) {
                            // The symmetric hamburger — direction-neutral: "tap
                            // to reveal the panel".
                            Icons.Default.Menu
                        } else {
                            // The canonical "collapse" glyph — AutoMirrored:
                            // flips with the reading direction.
                            Icons.AutoMirrored.Filled.MenuOpen
                        },
                        contentDescription = stringResource(
                            if (collapsed) R.string.secondary_panel_expand
                            else R.string.secondary_panel_collapse
                        ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (hideControlEnabled) {
                    IconButton(
                        onClick = onHide,
                        modifier = Modifier.testTag("btn_secondary_hide")
                    ) {
                        Icon(
                            // The symmetric X glyph — direction-neutral in
                            // BOTH reading directions; the content
                            // description carries the precise action.
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.secondary_panel_hide),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (collapsed) {
                // Icon strip: the two logical sections' fixed markers.
                Icon(
                    Icons.Default.TouchApp,
                    contentDescription = stringResource(R.string.secondary_panel_context_section),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .size(22.dp)
                        .testTag("secondary_context_icon_collapsed")
                )
                Icon(
                    Icons.Default.PushPin,
                    contentDescription = stringResource(R.string.secondary_panel_pinned_section),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .size(22.dp)
                        .testTag("secondary_pinned_icon_collapsed")
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    // ---------------- Contextual Section ----------------
                    Text(
                        text = stringResource(R.string.secondary_panel_context_section),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("secondary_context_section_title")
                    )
                    ContextRow(
                        icon = Icons.Default.TouchApp,
                        label = stringResource(R.string.secondary_panel_current_screen),
                        value = currentDestinationLabel,
                        tag = "secondary_context_destination"
                    )
                    ContextRow(
                        icon = Icons.Default.Psychology,
                        label = stringResource(R.string.secondary_panel_workspace),
                        value = workspaceName,
                        tag = "secondary_context_workspace"
                    )
                    ContextRow(
                        icon = Icons.Default.FolderOpen,
                        label = stringResource(R.string.secondary_panel_project),
                        value = projectName
                            ?: stringResource(R.string.secondary_panel_no_project),
                        tag = "secondary_context_project"
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 10.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    // ---------------- Pinned Items / Tools ----------------
                    Text(
                        text = stringResource(R.string.secondary_panel_pinned_section),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("secondary_pinned_section_title")
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .fillMaxWidth()
                            .testTag("secondary_pinned_empty")
                    ) {
                        Text(
                            text = stringResource(R.string.secondary_panel_pinned_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}

/** One contextual fact row — an icon, a label and the REAL value (no fabrication). */
@Composable
private fun ContextRow(
    icon: ImageVector,
    label: String,
    value: String,
    tag: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .padding(horizontal = 10.dp, vertical = 3.dp)
            .fillMaxWidth()
            .testTag(tag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
