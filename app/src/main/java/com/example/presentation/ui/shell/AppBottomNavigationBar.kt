package com.example.presentation.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuOpen
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.presentation.ui.navigation.TopLevelDestination

/**
 * ============================================================================
 * AppBottomNavigationBar — the ONE shared bottom-bar component (Step 2)
 * ============================================================================
 *
 * D-14's general rule: «لا تُكرر آليات الشريط السفلي في أكثر من نمط دون
 * ضرورة معمارية» — bottom-bar mechanisms are not duplicated across
 * modes. This is the SINGLE bottom bar the shell owns; it renders for
 * Bottom Navigation (every width) and for Adaptive Navigation on compact
 * widths (the documented adaptive necessity), composed from the ONE
 * [TopLevelDestination] taxonomy. There is no second copy anywhere.
 *
 * It is pure chrome: navigation intents are delegated to the caller's
 * [onNavigateToTopLevel] (the shell routes them through the single
 * WorkspaceNavigationCoordinator); this component holds no NavController
 * and no state of its own.
 *
 * The Step 2 "Lock Taskbar" behavior (D-14 mode 1, a setting WITHIN
 * Bottom Navigation):
 *
 *  - [lockTaskbar] = true (the default): the bar stays pinned and
 *    visible — exactly the pre-Step-2 production behavior.
 *  - [lockTaskbar] = false: the bar gains a hide affordance (the small
 *    «إخفاء» chevron row under it); hiding swaps the bar for a compact
 *    recall handle [BottomBarRecallHandle] pinned at the bottom edge —
 *    D-14's «وسيلة واضحة لاستدعاء الشريط بعد إخفائه». The hidden state
 *    is EPHEMERAL (rememberSaveable in the shell, reset on app
 *    restart): the docs specify a runtime hide/recall, not a persisted
 *    one — a persisted hidden bar could strand a user who forgot how it
 *    was hidden (recorded interpretation, not an invented policy).
 *
 * The IME-yield gate (§4A-refine) stays in the SHELL — it decides
 * whether the bar's region is occupied, not how the bar renders; this
 * component is composed only when that gate says the region is the
 * bar's.
 */
@Composable
fun AppBottomNavigationBar(
    destinations: List<TopLevelDestination>,
    currentRoute: String?,
    onNavigateToTopLevel: (String) -> Unit,
    /** Bottom Navigation's "Lock Taskbar" setting (D-14 mode 1). */
    lockTaskbar: Boolean = true,
    /** The ephemeral user-hidden state (only meaningful when unlocked). */
    hiddenByUser: Boolean = false,
    onHide: () -> Unit = {},
    onRecall: () -> Unit = {},
    labelFor: @Composable (Int) -> String,
    modifier: Modifier = Modifier
) {
    if (hiddenByUser && !lockTaskbar) {
        // Unlocked + hidden: the clear recall affordance D-14 requires —
        // a compact, always-visible handle at the bottom edge. It never
        // hides itself; recalling brings the full bar back.
        BottomBarRecallHandle(onRecall = onRecall, modifier = modifier)
        return
    }
    Column(modifier = modifier) {
        NavigationBar(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.navigationBars)
                .testTag("main_bottom_nav")
        ) {
            destinations.forEach { destination ->
                BottomDestination(
                    selected = currentRoute == destination.route,
                    onClick = { onNavigateToTopLevel(destination.route) },
                    icon = destination.icon,
                    label = labelFor(destination.labelRes),
                    tag = destination.tag
                )
            }
        }
        // The hide affordance exists ONLY when the bar is unlocked — a
        // locked bar is pinned by definition and offers no hiding.
        if (!lockTaskbar) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .testTag("bottom_nav_hide_affordance")
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(
                        onClick = onHide,
                        modifier = Modifier.testTag("btn_bottom_nav_hide")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ExpandLess,
                            contentDescription = stringResource(R.string.bottom_nav_hide),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.height(20.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * The clear recall affordance for the unlocked-hidden bottom bar (D-14
 * mode 1: «يجب توفير وسيلة واضحة لاستدعاء الشريط بعد إخفائه»). A slim
 * full-width handle with an explicit label — never a mystery gesture.
 */
@Composable
private fun BottomBarRecallHandle(
    onRecall: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .windowInsetsPadding(WindowInsets.navigationBars)
            .testTag("bottom_nav_recall")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        ) {
            IconButton(
                onClick = onRecall,
                modifier = Modifier.testTag("btn_bottom_nav_recall")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.MenuOpen,
                    contentDescription = stringResource(R.string.bottom_nav_recall),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = stringResource(R.string.bottom_nav_recall),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * One bottom destination item — extracted verbatim from the pre-Step-2
 * MainAppScreen (same NavigationBarItem structure, same test tags), so
 * the existing shell tests keep pinning the exact same semantics. A
 * RowScope extension, exactly like the original: NavigationBarItem is
 * itself a RowScope extension (the bar's content scope).
 */
@Composable
private fun androidx.compose.foundation.layout.RowScope.BottomDestination(
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector,
    label: String,
    tag: String
) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = { Icon(icon, contentDescription = label) },
        label = { Text(label) },
        modifier = Modifier.testTag(tag)
    )
}
