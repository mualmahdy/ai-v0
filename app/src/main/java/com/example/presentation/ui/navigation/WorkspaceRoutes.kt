package com.example.presentation.ui.navigation

/**
 * ============================================================================
 * WorkspaceRoutes — the real navigation graph of the smart workspace
 * ============================================================================
 *
 * Five context-centric primary destinations (the bottom NavigationBar on
 * compact widths / the side NavigationRail on medium+ widths — composed
 * from the ONE topLevelDestinations taxonomy): home / chat(studio) /
 * projects / activity / more.
 *
 * Secondary sections are reachable from the "المزيد" capability center's
 * three groups (Workspace / Intelligence / Governance & System). Every
 * destination maps to a real backend capability surface — nothing is
 * decorative.
 */
object WorkspaceRoutes {
    const val HOME = "home"
    const val STUDIO = "studio"
    const val PROJECTS = "projects"
    const val ACTIVITY = "activity"
    const val KNOWLEDGE = "knowledge"
    const val FILES = "files"
    const val MORE = "more"

    const val PROVIDERS = "providers"

    /**
     * PHASE 6 (§7.2 — the Budget→Providers direction): the providers surface
     * gains an OPTIONAL focus argument — the resource whose card the Budget
     * Providers section pointed at ("فتح المورد"). The screen scrolls to and
     * highlights that resource; a missing identity stays a real miss (the
     * honest "not found" state), never auto-created. Optional with a
     * default, so plain `navigate("providers")` keeps matching.
     */
    const val PROVIDERS_PATTERN = "$PROVIDERS?focusResourceId={focusResourceId}"

    /** Builds the providers route with an optional focus resource. */
    fun providers(focusResourceId: String? = null): String =
        if (focusResourceId == null) PROVIDERS
        else "$PROVIDERS?focusResourceId=$focusResourceId"
    const val TASKS = "tasks"
    const val DECISION = "decision"
    const val RADAR = "radar"
    const val GOVERNANCE = "governance"
    const val EXTENSIONS = "extensions"
    const val SETTINGS = "settings"

    /**
     * STAGE 7 — the accounting budget surface: period balances, the
     * append-only ledger, holds, and per-provider calculated cost (the
     * Stage-1..6 budget intelligence system's first UI consumer).
     *
     * PHASE 6 (§7 — P6-LINK): the SAME route gains OPTIONAL typed deep-link
     * arguments (all nullable with defaults — plain `navigate("budget")`
     * keeps matching, so no existing caller or back-stack behavior changes).
     * The arguments are a NAVIGATION HANDOFF between the Budget and
     * Providers/Studio surfaces (typed builder + single parse point), never
     * an authorization: every read re-verifies its live scope.
     */
    const val BUDGET = "budget"

    /** The Budget section the deep link opens (the tab to select). */
    enum class BudgetTab { OVERVIEW, PROVIDERS, POLICY, PRICING, LEDGER }

    /**
     * The full route pattern with the OPTIONAL deep-link arguments: the
     * section tab, and the typed identity filter for the Providers & Models
     * section (stable ids, never display names).
     */
    const val BUDGET_PATTERN =
        "$BUDGET?tab={tab}&providerId={providerId}&serviceId={serviceId}" +
            "&resourceId={resourceId}&modelId={modelId}"

    /**
     * Builds the concrete budget route. With NO arguments this is plain
     * [BUDGET] — the exact string every existing caller navigates with.
     */
    fun budget(
        tab: BudgetTab? = null,
        providerId: String? = null,
        serviceId: String? = null,
        resourceId: String? = null,
        modelId: String? = null
    ): String {
        val args = buildMap {
            // The tab travels LOWERCASE in the route string (the
            // conventional query form — `budget?tab=providers`); the single
            // parse point (MainAppScreen) matches case-insensitively.
            tab?.let { put("tab", it.name.lowercase()) }
            providerId?.let { put("providerId", it) }
            serviceId?.let { put("serviceId", it) }
            resourceId?.let { put("resourceId", it) }
            modelId?.let { put("modelId", it) }
        }
        if (args.isEmpty()) return BUDGET
        return BUDGET + "?" + args.entries.joinToString("&") { "${it.key}=${it.value}" }
    }

    /** CLOSURE §11 — System Health (repair / recovery surface). */
    const val HEALTH = "health"

    /** UNIFIED OBJECT EXPLORER (report gap: discoverability). */
    const val EXPLORER = "explorer"

    /**
     * D-FIW-8 (FIW Stage 4): the unified EXECUTION CENTER — one destination
     * per task/execution (nav argument: the taskId, the ExecutionHost
     * registry key). The first (and only) route in the graph that carries a
     * path argument.
     */
    const val EXECUTION_DETAIL = "execution_detail"

    /** The full route pattern for [EXECUTION_DETAIL] with its taskId argument. */
    const val EXECUTION_DETAIL_PATTERN = "$EXECUTION_DETAIL/{taskId}"

    /** Builds the concrete route for one execution's detail destination. */
    fun executionDetail(taskId: String): String = "$EXECUTION_DETAIL/$taskId"

    /**
     * PHASE 5 (Contract V1.2 §3.3 / §10.6 — P5-F3): the project-scoped
     * ARTIFACT BROWSER — the ONE secondary destination Phase 5 adds (no new
     * Top-Level destination). The route CARRIES its project scope; the
     * service re-verifies the scope on every request (a route argument is
     * never an authorization). No external deep links.
     */
    const val ARTIFACTS = "artifacts"
    const val ARTIFACTS_PATTERN = "$ARTIFACTS/{workspaceId}/{projectId}"
    fun artifacts(workspaceId: String, projectId: Long): String = "$ARTIFACTS/$workspaceId/$projectId"

    val topLevel: List<String> = listOf(HOME, STUDIO, PROJECTS, ACTIVITY, MORE)

    fun isTopLevel(route: String?): Boolean = topLevel.contains(route)
}
