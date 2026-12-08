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
import androidx.compose.ui.unit.dp
import com.example.R

/**
 * ============================================================================
 * SecondaryPanel — the OPTIONAL contextual side panel (Step 2)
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
 *  - **Pinned Items / Tools** — the user-pinned tools that stay
 *    available across screens. Step 2 ships the section with its
 *    HONEST empty state: no pinning mechanism is specified in this
 *    order (D-14 lists pinning management under settings; the remainder
 *    of OD-01 stays open), and an invented starter set would be exactly
 *    the fabricated content this project forbids.
 *
 * INDEPENDENT collapse ([collapsed] + [onToggleCollapsed]): the panel
 * narrows to an icon strip — its own state, independent of the primary
 * side bar's. Collapsing/expanding (or the shell showing/hiding the
 * panel entirely) NEVER touches the NavHost, the back stack or the
 * workspace content's composition — the panel is a layout SIBLING, so
 * the current screen keeps its state by construction («يجب أن تكون كل
 * لوحة قابلة للطي دون فقد حالة الشاشة الحالية»).
 *
 * POSITION (D-14 §0.3): the shell places this panel LAST in its Row —
 * the END edge in both reading directions (left in RTL, right in LTR)
 * through Start/End layout semantics; no physical coordinates.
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
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = (if (modifier == Modifier) Modifier else modifier)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .testTag("secondary_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(if (collapsed) 56.dp else 264.dp)
                .animateContentSize()
                .padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // The panel's OWN independent collapse/expand toggle.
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
