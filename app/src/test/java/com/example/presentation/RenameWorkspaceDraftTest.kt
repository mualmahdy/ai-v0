package com.example.presentation

import com.example.presentation.ui.components.RenameWorkspaceDraft
import com.example.presentation.ui.components.RenameWorkspaceDraft.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PHASE 5 (Contract V1.2 §4.4.C — P5-F4): the Workspace rename validation —
 * the dialog's Save control is enabled only for a real, acceptable change.
 */
class RenameWorkspaceDraftTest {

    @Test
    fun `a blank draft is rejected - empty or whitespace only`() {
        assertEquals(Problem.BLANK, RenameWorkspaceDraft.problemOf("", rejected = false))
        assertEquals(Problem.BLANK, RenameWorkspaceDraft.problemOf("   \t", rejected = false))
        assertFalse(RenameWorkspaceDraft.canSave("   ", "Old", Problem.BLANK))
    }

    @Test
    fun `the length limit is inclusive at 80 and counts the trimmed name`() {
        val eighty = "a".repeat(80)
        assertNull(RenameWorkspaceDraft.problemOf(eighty, rejected = false))
        assertNull(RenameWorkspaceDraft.problemOf("  $eighty  ", rejected = false))
        assertEquals(Problem.TOO_LONG, RenameWorkspaceDraft.problemOf(eighty + "a", rejected = false))
        assertEquals(Problem.TOO_LONG, RenameWorkspaceDraft.problemOf(" " + eighty + "a", rejected = false))
        assertFalse(RenameWorkspaceDraft.canSave(eighty + "a", "Old", Problem.TOO_LONG))
    }

    @Test
    fun `an unchanged name has nothing to save - even with surrounding whitespace`() {
        assertFalse(RenameWorkspaceDraft.canSave("Old", "Old", problem = null))
        assertFalse(RenameWorkspaceDraft.canSave("  Old  ", "Old", problem = null))
        assertTrue(RenameWorkspaceDraft.canSave("New", "Old", problem = null))
        assertTrue(RenameWorkspaceDraft.canSave("  New  ", "Old", problem = null))
    }

    @Test
    fun `a service rejection is reported only for an otherwise acceptable draft`() {
        assertEquals(Problem.REJECTED, RenameWorkspaceDraft.problemOf("New", rejected = true))
        assertNull(RenameWorkspaceDraft.problemOf("New", rejected = false))
        // An unusable draft reports its own problem first.
        assertEquals(Problem.BLANK, RenameWorkspaceDraft.problemOf(" ", rejected = true))
        assertFalse(RenameWorkspaceDraft.canSave("New", "Old", Problem.REJECTED))
    }

    @Test
    fun `the typing cap is wider than the name limit so an over-limit draft is shown its reason, never clipped`() {
        assertTrue(RenameWorkspaceDraft.INPUT_CAP > RenameWorkspaceDraft.MAX_NAME_LENGTH)
        assertTrue(RenameWorkspaceDraft.MAX_NAME_LENGTH == 80)
    }
}
