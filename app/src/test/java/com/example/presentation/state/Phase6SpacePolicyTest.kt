package com.example.presentation.state

import com.example.presentation.state.Phase6SpacePolicy.HeaderAction
import com.example.presentation.state.Phase6SpacePolicy.HeaderLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase6SpacePolicyTest {

    private val focusActions = setOf(
        HeaderAction.CONTEXT, HeaderAction.POLICY, HeaderAction.SESSIONS,
        HeaderAction.SETTINGS, HeaderAction.NEW_SESSION
    )

    @Test
    fun `header layout follows focus first then width`() {
        assertEquals(HeaderLayout.FOCUS, Phase6SpacePolicy.headerLayout(1200, focus = true))
        assertEquals(HeaderLayout.STACKED, Phase6SpacePolicy.headerLayout(719, focus = false))
        assertEquals(HeaderLayout.INLINE, Phase6SpacePolicy.headerLayout(720, focus = false))
    }

    @Test
    fun `at 320dp the extras overflow and the journey actions stay visible`() {
        val plan = Phase6SpacePolicy.planActions(320, 16, focusActions)
        assertEquals(
            listOf(HeaderAction.CONTEXT, HeaderAction.SETTINGS, HeaderAction.NEW_SESSION),
            plan.inline
        )
        assertEquals(listOf(HeaderAction.POLICY, HeaderAction.SESSIONS), plan.overflow)
    }

    @Test
    fun `identity keeps its minimum at every phone width and nothing is lost`() {
        for (width in 320..480) {
            for (reserved in listOf(16, 64)) {
                val plan = Phase6SpacePolicy.planActions(width, reserved, focusActions)
                val buttons = plan.inline.size + if (plan.overflow.isEmpty()) 0 else 1
                val identity = width - reserved - buttons * Phase6SpacePolicy.ACTION_SLOT_DP
                assertTrue("width=$width identity=$identity", identity >= Phase6SpacePolicy.IDENTITY_MIN_WIDTH_DP)
                assertEquals(focusActions, (plan.inline + plan.overflow).toSet())
            }
        }
    }

    @Test
    fun `wide enough shows everything inline`() {
        val plan = Phase6SpacePolicy.planActions(480, 16, focusActions)
        assertTrue(plan.overflow.isEmpty())
        assertEquals(5, plan.inline.size)
    }

    @Test
    fun `signed ledger effects read as positive consumption and warn`() {
        val usage = Phase6SpacePolicy.budgetUsage(-0.25f, 0.10f)
        assertEquals(25, usage.consumedPercent)
        assertEquals(10, usage.heldPercent)
        assertFalse(usage.warning)
        assertTrue(Phase6SpacePolicy.budgetUsage(-0.95f, 0f).warning)
        assertTrue(Phase6SpacePolicy.budgetUsage(-0.50f, 0.30f).warning)
    }

    @Test
    fun `credit and missing limit stay honest`() {
        assertEquals(0, Phase6SpacePolicy.budgetUsage(0.20f, 0f).consumedPercent)
        assertNull(Phase6SpacePolicy.budgetUsage(Float.NaN, Float.NaN).consumedPercent)
    }
}
