package com.example.presentation.state

import kotlin.math.roundToInt

/**
 * Phase 6 space engineering — pure arithmetic (no Compose) so every
 * allocation decision is unit-testable and lives in ONE place.
 */
object Phase6SpacePolicy {

    /** From this width the studio header fits identity + chips + actions on one row. */
    const val INLINE_HEADER_MIN_WIDTH_DP = 720

    /** Reading column cap for the conversation timeline and composer. */
    const val READING_MAX_WIDTH_DP = 840

    /** Content cap for the budget sections (cards and money rows). */
    const val BUDGET_CONTENT_MAX_WIDTH_DP = 720

    /** One icon button (the minimum touch target). */
    const val ACTION_SLOT_DP = 48

    /** The identity block (session + workspace) is never squeezed below this. */
    const val IDENTITY_MIN_WIDTH_DP = 112

    enum class HeaderLayout { STACKED, INLINE, FOCUS }

    fun headerLayout(widthDp: Int, focus: Boolean): HeaderLayout = when {
        focus -> HeaderLayout.FOCUS
        widthDp >= INLINE_HEADER_MIN_WIDTH_DP -> HeaderLayout.INLINE
        else -> HeaderLayout.STACKED
    }

    /** Declaration order is the DISPLAY order; lower [priority] stays visible longer. */
    enum class HeaderAction(val priority: Int, val mandatory: Boolean = false) {
        CONTEXT(2),
        POLICY(3),
        SESSIONS(4),
        PANEL(5),
        SETTINGS(1, mandatory = true),
        NEW_SESSION(0, mandatory = true)
    }

    data class ActionPlan(val inline: List<HeaderAction>, val overflow: List<HeaderAction>)

    /**
     * Splits [wanted] into icon buttons and an overflow menu so the identity
     * keeps [IDENTITY_MIN_WIDTH_DP]. [reservedDp] is the width already taken
     * by paddings, the drawer button, chips and the progress spinner.
     * Nothing is ever dropped.
     */
    fun planActions(widthDp: Int, reservedDp: Int, wanted: Set<HeaderAction>): ActionPlan {
        val ordered = wanted.sortedBy { it.ordinal }
        val slots = ((widthDp - reservedDp - IDENTITY_MIN_WIDTH_DP) / ACTION_SLOT_DP).coerceAtLeast(0)
        if (ordered.size <= slots) return ActionPlan(ordered, emptyList())
        // One slot goes to the overflow button itself.
        val optionalSlots = (slots - ordered.count { it.mandatory } - 1).coerceAtLeast(0)
        val kept = ordered.filterNot { it.mandatory }
            .sortedBy { it.priority }
            .take(optionalSlots)
            .toSet()
        val (inline, overflow) = ordered.partition { it.mandatory || it in kept }
        return ActionPlan(inline, overflow)
    }

    data class BudgetUsage(val consumedPercent: Int?, val heldPercent: Int?, val warning: Boolean)

    private const val BUDGET_WARNING_PERCENT = 80

    /**
     * Ledger effects are SIGNED (spend is negative: available = limit +
     * posted - holds), so consumption is the negated posted ratio. A net
     * credit reads as 0% consumed. NaN (no limit) reads as null.
     */
    fun budgetUsage(postedToLimit: Float, holdsToLimit: Float): BudgetUsage {
        val consumed = if (postedToLimit.isNaN()) null
        else (-postedToLimit * 100).roundToInt().coerceAtLeast(0)
        val held = if (holdsToLimit.isNaN()) null
        else (holdsToLimit * 100).roundToInt().coerceAtLeast(0)
        val committed = (consumed ?: 0) + (held ?: 0)
        return BudgetUsage(consumed, held, committed >= BUDGET_WARNING_PERCENT)
    }
}
