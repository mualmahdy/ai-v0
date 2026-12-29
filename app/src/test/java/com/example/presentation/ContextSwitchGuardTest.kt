package com.example.presentation

import com.example.presentation.state.UnsavedWork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** PHASE 5 (Contract V1.2 §8): the pure unsaved-work detector — only real state, never fabricated. */
class ContextSwitchGuardTest {

    @Test
    fun `nothing to lose yields NONE`() {
        assertEquals(UnsavedWork.NONE, UnsavedWork.detect(promptInput = "   ", attachmentDraftCount = 0, importingAttachment = false, artifactCanvasEdits = false))
        assertFalse(UnsavedWork.detect("", 0, false, false).isPresent)
    }

    @Test
    fun `each kind of unsaved work is detected on its own and together`() {
        assertTrue(UnsavedWork.detect("مسودة", 0, false, false).composerDraft)
        assertEquals(3, UnsavedWork.detect("", 3, false, false).attachmentDrafts)
        assertTrue(UnsavedWork.detect("", 0, true, false).importingAttachment)
        assertTrue(UnsavedWork.detect("", 0, false, true).artifactCanvasEdits)
        val all = UnsavedWork.detect("x", 1, true, true)
        assertTrue(all.isPresent && all.composerDraft && all.importingAttachment && all.artifactCanvasEdits && all.attachmentDrafts == 1)
    }

    @Test
    fun `a negative draft count is clamped, never reported as work`() {
        assertFalse(UnsavedWork.detect("", -2, false, false).isPresent)
    }
}
