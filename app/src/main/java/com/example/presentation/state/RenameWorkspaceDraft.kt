package com.example.presentation.state

/**
 * PHASE 5 (Contract V1.2 §4.4.C / §8 — P5-F4): the Workspace rename draft's
 * validation and where the draft lives. Pure — no Compose, no storage.
 *
 * The draft itself is held by the OWNING feature ViewModel (SettingsViewModel)
 * — NOT inside the rename dialog's popup composition — so the typed input is
 * unsaved work that survives an Activity recreation and the dialog's own
 * lifetime (§8: rename-dialog input must never be dropped silently). The
 * dialog is stateless and renders exactly the draft it is handed.
 */
object RenameWorkspaceDraft {
    /** The longest workspace name the rename accepts. */
    const val MAX_NAME_LENGTH: Int = 80

    /** The dialog's typing cap (bounds the input; wider than the name limit so an over-limit draft meets its reason). */
    const val INPUT_CAP: Int = 200

    enum class Problem { BLANK, TOO_LONG, REJECTED }

    /** The reason the current draft cannot be saved (null = acceptable). */
    fun problemOf(draft: String, rejected: Boolean): Problem? = when {
        draft.isBlank() -> Problem.BLANK
        draft.trim().length > MAX_NAME_LENGTH -> Problem.TOO_LONG
        rejected -> Problem.REJECTED
        else -> null
    }

    /** Save is offered only for a real, acceptable change. */
    fun canSave(draft: String, initialName: String, problem: Problem?): Boolean =
        problem == null && draft.trim() != initialName
}
