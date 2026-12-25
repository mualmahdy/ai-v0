package com.example.presentation.ui.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.presentation.ui.navigation.TopLevelDestination

/**
 * ============================================================================
 * NavigationOverlays — PHASE 4 RESPONSIVE WORKSPACE's transient layers
 * ============================================================================
 *
 * The shell's two OVERLAY layers (the mission's §2.1/§2.2/§7.4):
 *
 *  - [PrimaryNavDrawerOverlay] — the START-side navigation drawer: the
 *    primary navigation's form on compact SIDE widths and the HIDDEN
 *    state's recall surface. It reserves ZERO permanent width (the
 *    workspace keeps everything); the scrim prevents accidental
 *    interaction with the content behind («مع خلفية مناسبة تمنع
 *    التفاعل العرضي»); selecting a destination closes it
 *    («يؤدي اختيار وجهة إلى إغلاق القائمة الجانبية تلقائياً»); tapping
 *    the scrim closes it; the shell's Back handler closes it BEFORE the
 *    navigation back («زر Back يغلقها قبل الرجوع إلى وجهة سابقة»).
 *
 *  - [SecondaryPanelOverlay] — the END-side contextual panel overlay:
 *    the secondary panel's user-invoked form where the space rule (or
 *    the width policy) keeps it from docking. It also reserves ZERO
 *    workspace width («لا تقتطع مساحة مساحة العمل») and opens ONLY on
 *    the user's explicit request — never automatically over the
 *    workspace.
 *
 * STRUCTURE: each overlay is TWO sibling [AnimatedVisibility] layers — a
 * scrim (fade only) and the panel (slide + fade). When [visible] is
 * false both layers compose NOTHING (no full-size box remains to
 * intercept the content's clicks — the overlay owns zero space when
 * closed).
 *
 * RTL/LTR (the mission's §7): the panels anchor through Alignment.Start
 * / Alignment.End (direction-aware by construction — right in RTL, left
 * in LTR); the slide animation's direction math is the ONLY place a
 * physical sign exists, derived from [LocalLayoutDirection] so the
 * motion matches the anchored edge in BOTH reading directions.
 *
 * Pure chrome: navigation intents delegate to the caller's
 * [onNavigateToTopLevel] (the single WorkspaceNavigationCoordinator —
 * never a second NavController); open/close states are TRANSIENT shell
 * UI state (rememberSaveable in the shell — never persisted); neither
 * layer ever touches the NavHost, the back stack or the composed
 * screens' state.
 */

/** The slide animation's duration (one shared cadence for both layers). */
private const val OVERLAY_ANIMATION_MS = 220

/**
 * The START-side navigation drawer overlay. Composed by the shell ONLY
 * when the resolver's primary form is DRAWER_OVERLAY (compact SIDE
 * widths, or the transient hidden state).
 *
 * @param drawerWidthDp the proportional drawer width from
 *   [com.example.presentation.ui.navigation.ShellGeometry.primaryDrawerWidthDp]
 *   (never the raw 220dp forced onto a narrow shell).
 * @param canDock whether a DOCKED form exists at this width (>=600dp) —
 *   the dock affordance re-anchors the sidebar; inapplicable below it.
 * @param onDock re-docks the sidebar (clears the transient hidden
 *   request — never writes a preference).
 */
@Composable
fun PrimaryNavDrawerOverlay(
    visible: Boolean,
    drawerWidthDp: Int,
    destinations: List<TopLevelDestination>,
    currentRoute: String?,
    onNavigateToTopLevel: (String) -> Unit,
    onDock: () -> Unit,
    onDismiss: () -> Unit,
    labelFor: @Composable (Int) -> String,
    canDock: Boolean,
    modifier: Modifier = Modifier
) {
    val scrimDescription = stringResource(R.string.overlay_scrim_close)
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    // Layer 1 — the scrim (fade only): taps on it dismiss the drawer; the
    // content behind is not touchable while it stands.
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(animationSpec = tween(OVERLAY_ANIMATION_MS)),
        exit = fadeOut(animationSpec = tween(OVERLAY_ANIMATION_MS))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim)
                .testTag("nav_drawer_scrim")
                .clickable(onClick = onDismiss)
                .semantics { contentDescription = scrimDescription }
        )
    }

    // Layer 2 — the panel (slide from the START edge + fade).
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(animationSpec = tween(OVERLAY_ANIMATION_MS)) {
            // Slide IN from the START edge: negative offset in LTR (from
            // the left), positive in RTL (from the right) — the motion
            // matches the panel's Start alignment in both directions.
            if (isRtl) it else -it
        } + fadeIn(animationSpec = tween(OVERLAY_ANIMATION_MS)),
        exit = slideOutHorizontally(animationSpec = tween(OVERLAY_ANIMATION_MS)) {
            if (isRtl) it else -it
        } + fadeOut(animationSpec = tween(OVERLAY_ANIMATION_MS))
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                modifier = Modifier
                    // A Box's default child placement IS the START corner
                    // (direction-aware: right in RTL, left in LTR).
                    .fillMaxHeight()
                    .width(drawerWidthDp.dp)
                    .windowInsetsPadding(WindowInsets.systemBars)
                    .testTag("nav_drawer_panel")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // The drawer's close affordance: a 48dp icon button at
                    // the panel's far (END) corner — the anchored edge gets
                    // the content, the free edge gets the close control.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("btn_nav_drawer_close")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.sidebar_drawer_close),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    PrimaryNavDrawerContent(
                        destinations = destinations,
                        currentRoute = currentRoute,
                        onNavigateToTopLevel = onNavigateToTopLevel,
                        onDock = onDock,
                        labelFor = labelFor,
                        canDock = canDock
                    )
                }
            }
        }
    }
}

/**
 * The END-side secondary panel overlay. Composed by the shell ONLY on the
 * user's explicit invocation (the resolver says the panel is enabled but
 * cannot dock); it wraps the SAME [SecondaryPanel] component (one panel —
 * never a second implementation) with the proportional overlay width and
 * a close affordance. Zero workspace width is consumed.
 */
@Composable
fun SecondaryPanelOverlay(
    visible: Boolean,
    overlayWidthDp: Int,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    panelContent: @Composable () -> Unit
) {
    val scrimDescription = stringResource(R.string.overlay_scrim_close)
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    // Layer 1 — the scrim (fade only).
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(animationSpec = tween(OVERLAY_ANIMATION_MS)),
        exit = fadeOut(animationSpec = tween(OVERLAY_ANIMATION_MS))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim)
                .testTag("secondary_overlay_scrim")
                .clickable(onClick = onDismiss)
                .semantics { contentDescription = scrimDescription }
        )
    }

    // Layer 2 — the panel (slide from the END edge + fade).
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(animationSpec = tween(OVERLAY_ANIMATION_MS)) {
            // Slide IN from the END edge: positive offset in LTR (from the
            // right), negative in RTL (from the left).
            if (isRtl) -it else it
        } + fadeIn(animationSpec = tween(OVERLAY_ANIMATION_MS)),
        exit = slideOutHorizontally(animationSpec = tween(OVERLAY_ANIMATION_MS)) {
            if (isRtl) -it else it
        } + fadeOut(animationSpec = tween(OVERLAY_ANIMATION_MS))
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .fillMaxHeight()
                    .width(overlayWidthDp.dp)
                    .windowInsetsPadding(WindowInsets.systemBars)
                    .testTag("secondary_overlay_panel")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // The overlay's close affordance: a 48dp icon button at
                    // the panel's far (END) corner.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("btn_secondary_overlay_close")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(
                                    R.string.secondary_panel_overlay_close
                                ),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    panelContent()
                }
            }
        }
    }
}

/**
 * The TopBar's END-side affordance that opens the secondary panel
 * (dock-restoring or overlay). Shown ONLY when the resolver says the
 * panel is enabled but not currently docked — a persistent, clearly
 * labeled 48dp button (the mission's «وسيلة واضحة ومتاحة دائماً» for
 * the panel while it is not visible).
 */
@Composable
fun SecondaryPanelRecallButton(
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(
        onClick = onOpen,
        modifier = modifier.testTag("btn_open_secondary_panel")
    ) {
        Icon(
            imageVector = Icons.Default.Workspaces,
            contentDescription = stringResource(R.string.secondary_panel_open),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * The TopBar's START-side affordance that opens the navigation drawer.
 * Shown ONLY when the primary navigation renders in the drawer family
 * (compact SIDE widths or the transient hidden state) — the persistent
 * recall button the mission requires («زر واضح ومتاح دائماً»).
 */
@Composable
fun NavDrawerRecallButton(
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(
        onClick = onOpen,
        modifier = modifier.testTag("btn_open_nav_drawer")
    ) {
        Icon(
            imageVector = Icons.Default.Menu,
            contentDescription = stringResource(R.string.sidebar_drawer_open),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
