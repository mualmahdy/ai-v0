package com.example.presentation.ui.navigation

import androidx.navigation.NavHostController

/**
 * ============================================================================
 * WorkspaceNavigationCoordinator — STEP 1 of the UI restructuring path:
 * navigation back-stack semantics & state restoration
 * ============================================================================
 *
 * The shell's SINGLE navigation authority. Every navigation intent in the
 * app shell routes through this coordinator — the bottom NavigationBar /
 * NavigationRail tabs, the TopBar settings entry, the screen-driven
 * `onNavigate` lambdas and the execution center's back affordance.
 *
 * It implements the product-owner-approved Back Navigation Contract
 * (2026-12-07, "STEP 1" execution order — resolves open decision OD-07):
 *
 *  1. Back returns the user to the IMMEDIATE entry source of the current
 *     destination (not to the start destination / home hub).
 *  2. The previous screen is RESTORED — its saved state, not a new
 *     instance (the source stays in the back stack below the secondary).
 *  3. No project / workspace / session / task context is lost.
 *  4. Transient layers (Dialog / Bottom Sheet / Popup / Drawer) close
 *     first — provided by the window-based layer components themselves
 *     (framework behavior; this coordinator never bypasses a layer).
 *  5. Back at the app root follows the platform's natural exit behavior
 *     (NavController disables its callback at the root destination — the
 *     coordinator adds no interception of its own).
 *  6. Top-level tab navigation keeps its own contract: each tab restores
 *     exactly its own saved state, and NO tab's saved state may ever
 *     contain a secondary destination.
 *
 * WHY THE OLD CODE COULD NOT SATISFY BOTH CONTRACTS AT ONCE (root cause,
 * verified against the androidx.navigation 2.8.9 sources):
 *
 * `popBackStack(route, inclusive = false, saveState = true)` saves every
 * popped entry as ONE back-stack segment, keyed BOTH to the bottom-most
 * popped destination AND to the pop target. `navigate(tab)` with
 * `restoreState = true` later restores that WHOLE segment. So when a
 * secondary was stacked above its parent tab and a tab switch popped
 * `[tab, secondary]` together, re-selecting the tab resurrected the
 * secondary on top of it — the tab appeared selected while the content
 * never moved (the documented "restoreState poisoning" this shell's old
 * secondary lambda worked around by popping to the start destination,
 * which in turn destroyed the entry source of every secondary).
 *
 * THE FIX — two rules that hold simultaneously:
 *
 *  a. SECONDARY destinations are PUSHED on top of their entry source
 *     (plain `navigate` + `launchSingleTop`). Back therefore pops to the
 *     source, and the source's UI state survives the whole round trip:
 *     an entry that STAYS in the back stack keeps its SaveableStateHolder
 *     state (removed only when the entry is permanently popped —
 *     BackStackEntryIdViewModel.onCleared), and feature ViewModels are
 *     activity-scoped and never touched by navigation.
 *
 *  b. BEFORE a top-level tab switch saves the current tab's state, the
 *     secondary chain above the parent tab is DISCARDED without saving
 *     (`popBackStack(parent, inclusive = false, saveState = false)`).
 *     The segment saved for a tab is therefore always exactly [tab] —
 *     restoreState can never resurrect a secondary again.
 *
 * Back-stack invariant maintained by the coordinator: the stack is always
 * `[home, parentTab?, secondary...]` — at most ONE non-home top-level
 * entry above home at any time, because every top-level navigation pops
 * up to the start destination first. ONE exception (correction round,
 * Workstream B — TN-06/J8): [openSessionFromSecondary] pushes a top-level
 * destination (the studio) ON TOP of a secondary (the execution detail)
 * WITHOUT popping, so back returns to that secondary. For that window the
 * stack may hold TWO non-home top-level entries (the parent tab AND the
 * session layer); [currentParentTabRoute] therefore derives the parent as
 * the BOTTOM-MOST non-home top-level entry, which stays correct in both
 * shapes. The first subsequent tab switch discards the whole chain above
 * the parent tab unsaved (rule b) — the exception leaves no trace in any
 * tab's saved state.
 *
 * Not in scope (per the Step 1 order): the three approved navigation
 * MODES (Bottom / Side / Adaptive — decision D-14) are NOT implemented
 * here; this coordinator is mode-agnostic and will be composed by any of
 * the three shells. No parallel navigation system, no new dependency, no
 * destination re-definition — the routes stay in [WorkspaceRoutes].
 */
class WorkspaceNavigationCoordinator(
    private val navController: NavHostController
) {

    /**
     * Top-level tab switch (the five primary destinations): saves the
     * current tab's own state cleanly, restores the target tab's saved
     * state, and never resurrects a secondary destination.
     */
    fun navigateToTopLevel(route: String) {
        discardSecondaryChainAboveParent()
        navController.navigate(route) {
            popUpTo(navController.graph.startDestinationId) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    /**
     * Top-level switch WITHOUT restoring the target's saved state — used
     * only when the caller has just mutated the session (new session /
     * open session) so the destination must compose fresh. This preserves
     * the pinned TN-02 semantics: «محادثة جديدة» opens the studio with
     * the NEW session, never a restored old conversation.
     */
    fun navigateToTopLevelFresh(route: String) {
        discardSecondaryChainAboveParent()
        navController.navigate(route) {
            popUpTo(navController.graph.startDestinationId) { saveState = true }
            launchSingleTop = true
        }
    }

    /**
     * Secondary navigation: PUSH the destination on top of the entry
     * source (Back = the source, with its state intact). Defensive by
     * construction: a top-level route can never be stacked as a
     * secondary (that would break the one-parent-tab invariant), so it is
     * transparently routed to [navigateToTopLevel].
     */
    fun navigateToSecondary(route: String) {
        if (WorkspaceRoutes.isTopLevel(route)) {
            navigateToTopLevel(route)
            return
        }
        navController.navigate(route) {
            launchSingleTop = true
        }
    }

    /**
     * CORRECTION ROUND (Workstream B — journeys J8/TN-06): open a session
     * from a SECONDARY surface (the execution detail) WITHOUT destroying
     * the secondary that opened it.
     *
     * `navigateToTopLevelFresh` cannot be used here: its discard-first
     * switch pops the secondary chain above the parent tab (the execution
     * detail among it), so back from the studio landed on home — a silent
     * exception to the Back Navigation Contract (Back must return to the
     * IMMEDIATE entry source with its state; no exception is approved).
     *
     * Instead this pushes the destination ON TOP of the current entry —
     * plain `navigate` + `launchSingleTop`, no popUpTo, no restoreState:
     *
     *  - the studio composes fresh around the session the caller just
     *    opened (the studio VM is activity-scoped; `openSession()` ran
     *    before this call) — the TN-02 «fresh studio» guarantee holds;
     *  - the execution detail entry STAYS in the back stack below it, so
     *    Back pops to the detail WITH its state (its per-taskId VM is
     *    keyed in the ViewModelStore and survives untouched);
     *  - the FIRST tab switch afterwards discards the whole chain above
     *    the parent tab unsaved (rule b) — no tab's saved state can ever
     *    resurrect the detail or this session layer.
     *
     * The destination is normally top-level (STUDIO); pushing it here is
     * what makes this a session LAYER over a secondary rather than a tab
     * switch. [currentParentTabRoute] stays correct in this shape because
     * it derives the parent as the bottom-most non-home top-level entry.
     */
    fun openSessionFromSecondary(route: String) {
        navController.navigate(route) {
            launchSingleTop = true
        }
    }

    /**
     * The single screen-driven entry point (the `onNavigate` lambdas).
     * Screens pass routes dynamically — some are top-level (Home's
     * quick links to «المزيد»/«المشاريع», the Explorer's rows into the
     * studio), the rest are secondary. The branching rule is the
     * destination's own taxonomy, never the caller's identity.
     */
    fun navigate(route: String) {
        if (WorkspaceRoutes.isTopLevel(route)) {
            navigateToTopLevel(route)
        } else {
            navigateToSecondary(route)
        }
    }

    /** Back from a secondary surface — the natural stack pop (no interception). */
    fun goBack() {
        navController.popBackStack()
    }

    /**
     * The top-level tab that owns the current navigation chain — the
     * entry source's parent. Derived from the LIVE back stack (never from
     * a mirrored state that could go stale across process death or system
     * back): the BOTTOM-MOST non-home top-level entry on the stack.
     *
     * CORRECTION ROUND (Workstream B): previously this probed
     * `topLevel` in taxonomy order and returned the FIRST hit — valid
     * only while at most one non-home top-level entry existed. With
     * [openSessionFromSecondary] a top-level destination (the studio) can
     * sit ABOVE a secondary while a different tab owns the chain
     * (e.g. [home, more, tasks, execution_detail, studio]); the probe
     * would wrongly name STUDIO the parent and the discard-first switch
     * would then no-op above the wrong entry, letting the following
     * popUpTo save the whole chain as one poisoned segment. The
     * bottom-most rule returns MORE (the true owner) in that shape and
     * the exact same route in every pre-existing shape.
     *
     * Falls back to [WorkspaceRoutes.HOME] (e.g. a secondary pushed
     * directly from the work center — Home quick links).
     *
     * Public for tests: the acceptance suite asserts the parent identity
     * at every step of its journeys.
     */
    fun currentParentTabRoute(): String {
        return navController.currentBackStack.value
            .asSequence()
            .mapNotNull { entry -> entry.destination.route }
            .firstOrNull { route ->
                route != WorkspaceRoutes.HOME && WorkspaceRoutes.isTopLevel(route)
            }
            ?: WorkspaceRoutes.HOME
    }

    /**
     * RULE (b): discard the secondary chain above the parent tab WITHOUT
     * saving, so the subsequent `popUpTo(start){saveState=true}` saves a
     * segment that contains the tab alone. If a saved segment ever
     * contained a secondary, the tab's restoreState would resurrect it on
     * top of the restored tab (the poisoning documented above).
     *
     * Applies to EVERY parent — INCLUDING HOME (correction round,
     * Workstream C; the previous HOME special case is removed). Verified
     * against the androidx.navigation 2.8.9 sources
     * (`NavController.executePopOperations`):
     *
     *  - `popBackStack(route, inclusive = false, saveState = false)` keeps
     *    the route's own entry (and its state) and pops everything above
     *    it, each popped entry fully destroyed (ViewModels cleared, no
     *    saved state recorded). With parent == HOME the home entry itself
     *    is untouched — only the secondaries above it are discarded.
     *  - WITHOUT this discard, the following navigate's
     *    `popUpTo(start){saveState=true}` would save the secondary chain
     *    as ONE segment keyed to the bottom-most popped destination AND —
     *    because the pop is non-inclusive — to the POP TARGET (home) and
     *    its start-parents. A later `navigate(home){restoreState=true}`
     *    then finds that key and RESTORES the secondary segment on top of
     *    home (restoreStateInternal pushes the saved entries above the
     *    live stack): the journey Home → secondary → other tab → Home tab
     *    would resurrect the secondary instead of showing Home.
     *  - WITH the discard, the popUpTo in the following navigate pops
     *    nothing above home, so `savedState` is empty and home is keyed to
     *    `null` (the 2.8.9 sentinel that permanently blocks home from ever
     *    being keyed to a real segment) — exactly the state the standard
     *    bottom-navigation pattern relies on for every OTHER parent tab.
     *
     * Robust by construction: if the parent route is not on the stack
     * (never under the invariant, but defensive), popBackStack logs and
     * returns false — a harmless no-op, and the popUpTo in the following
     * navigate still cleans everything above home.
     */
    private fun discardSecondaryChainAboveParent() {
        val parent = currentParentTabRoute()
        navController.popBackStack(parent, inclusive = false, saveState = false)
    }
}
