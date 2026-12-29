package com.example.presentation.state

/**
 * PHASE 5 (Contract V1.2 §8 — P5-F4 / F1): the unsaved work a context switch
 * (workspace or project) would discard, detected from the OWNING features'
 * real state. Pure — no storage, no logic beyond "is there anything to lose".
 *
 * The switch entry points (SettingsViewModel for workspaces, ProjectsViewModel
 * for projects) ask for this snapshot BEFORE switching and surface an explicit
 * confirmation; nothing is ever dropped silently (§8.1.3) and a draft is never
 * shown under another context (§8.1.4 — the Studio sentinel clears the
 * composer on the scope change the user confirmed).
 */
data class UnsavedWork(
    /** Unsent Composer text. */
    val composerDraft: Boolean,
    /** Attachments selected or being prepared in the composer. */
    val attachmentDrafts: Int,
    /** An attachment import in flight. */
    val importingAttachment: Boolean,
    /** Unsaved Artifact Canvas edits. */
    val artifactCanvasEdits: Boolean
) {
    val isPresent: Boolean
        get() = composerDraft || attachmentDrafts > 0 || importingAttachment || artifactCanvasEdits

    companion object {
        val NONE = UnsavedWork(composerDraft = false, attachmentDrafts = 0, importingAttachment = false, artifactCanvasEdits = false)

        /** Detects unsaved work from the owning features' state (never fabricated). */
        fun detect(
            promptInput: String,
            attachmentDraftCount: Int,
            importingAttachment: Boolean,
            artifactCanvasEdits: Boolean
        ): UnsavedWork {
            val work = UnsavedWork(
                composerDraft = promptInput.isNotBlank(),
                attachmentDrafts = attachmentDraftCount.coerceAtLeast(0),
                importingAttachment = importingAttachment,
                artifactCanvasEdits = artifactCanvasEdits
            )
            return if (work.isPresent) work else NONE
        }
    }
}
