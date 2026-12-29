package com.example.presentation.ui.format

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * ============================================================================
 * DateInput — the PHASE 6 human date-field contract (§6.5/§6.7: «لا تجعل
 * epoch milliseconds حقلاً للمستخدم»)
 * ============================================================================
 *
 * The Budget editors' effective windows are entered as `yyyy-MM-dd` text and
 * PARSED HERE — at the presentation boundary — into the epoch-ms values the
 * ViewModels own. The live preview uses the SAME displayDateTime used
 * everywhere else, so the user sees exactly what will be stored. Blank
 * fields stay the caller's business (from = now, until = open-ended — the
 * honest semantics the editors document on the field itself).
 */
object DateInput {

    private val FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    /** The field's format hint (locale-neutral by contract — ISO dates). */
    const val PATTERN = "yyyy-MM-dd"

    /**
     * Parses one human date field to epoch-ms (UTC midnight of that day).
     * Blank text is NOT an error (the caller decides blank semantics); an
     * invalid non-blank text returns null and the editor shows its visible
     * validation error (never a silent coercion).
     */
    fun parseToEpochMs(text: String): Long? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        return try {
            LocalDate.parse(trimmed, FORMAT)
                .atStartOfDay(ZoneId.of("UTC"))
                .toInstant()
                .toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        }
    }

    /** The formatted preview of a parsed window edge (null = the honest dash). */
    @androidx.compose.runtime.Composable
    fun preview(epochMs: Long?): String =
        epochMs?.let { displayDateTime(it) } ?: "—"
}
