package com.example.presentation.state

/**
 * ============================================================================
 * UiText — the PHASE-3 bilingual message value for presentation state (D-16,
 * Wave 2: the ViewModel/UI-state layer)
 * ============================================================================
 *
 * ViewModels and state holders store this value INSTEAD of pre-built localized
 * text: a [Res] carries a STABLE string-resource key plus its positional
 * format arguments; the Presentation layer resolves the text at DISPLAY time
 * against the effective display locale (see `uiString(...)` in
 * `presentation/ui/format/LocalizedText.kt`). A [Raw] carries pre-built
 * text that is content, not chrome: user input, model output, provider
 * error text, radar rationale — shown verbatim, never translated.
 *
 * WHY a resource NAME (not the generated Int): the same message must survive
 * the DURABLE timeline-event store (Room schema unchanged — the stored
 * envelope carries this stable key, see [UiTextCodec]) and resource Ints are
 * NOT stable across builds. The keys are compile-time constants defined once
 * per feature and pinned by the Phase-3 parity/registry tests.
 *
 * No Android Context, Resources, or Compose API lives here — this file stays
 * pure Kotlin, JVM-testable as-is (the resolution seam belongs to the
 * Presentation layer only).
 */
sealed interface UiText {

    /**
     * A localized message: the string-resource KEY (e.g. "chat_vm_no_workspace")
     * plus the positional format arguments the resource expects (arg values
     * are dynamic payloads — names, counts, exception text — never more
     * localized chrome). Non-null values only: a null/unknown payload is
     * expressed by NOT passing an argument at all or by the resource's own
     * honest placeholder.
     */
    data class Res(val key: String, val args: List<Any> = emptyList()) : UiText

    /** Pre-built text shown verbatim (user content, domain data, raw errors). */
    data class Raw(val text: String) : UiText

    /**
     * A message composed of ORDERED localized parts (e.g. the scope-switch
     * notice) — the display resolves each part and joins them with a single
     * space. Parts may be [Res] or [Raw].
     */
    data class Joined(val parts: List<UiText>) : UiText

    companion object {
        /** Null-safe [Raw] construction (a null stays null — never ""). */
        fun rawOrNull(text: String?): UiText? = text?.let { Raw(it) }
    }
}

/**
 * The DURABLE timeline-event codec (Phase 3, Wave 2 — schema-preserving).
 *
 * Durable capability events store their message columns as strings; a [UiText.Res]
 * message is stored as an ENVELOPE (stable key + typed args) so a REOPENED
 * session can resolve it against the CURRENT display locale — the durable
 * record's MESSAGE IDENTITY is what persists, exactly the architecture the
 * Phase-3 scope prescribed ("resource identifiers or typed presentation
 * state in state holders"). Legacy rows (plain pre-envelope text, including
 * every session created before this change) decode as [UiText.Raw] and keep
 * rendering verbatim — no migration, no data loss, no behavior break.
 */
object UiTextCodec {

    /** Envelope marker — chosen to be impossible in honest user/tool text. */
    private const val MARKER = "@@uires@@"

    /** Field separator inside the envelope. */
    private const val SEP = '\u0000'

    /**
     * Encodes [text] for a durable string column: [UiText.Raw] as-is;
     * [UiText.Res] as the envelope `MARKER key [SEP arg]* SEP` where each arg is
     * type-tagged (`i:`/`l:`/`d:`/`s:`) so NUMBER args keep their numeric
     * identity (they re-enter the localized format at display time and
     * render locale digits, not frozen Latin ones).
     *
     * The envelope ALWAYS TERMINATES with [SEP] (a NUL that honest user/
     * tool/provider text never ends with) — the marker-collision guard:
     * a plain-text value that merely happens to BEGIN with the marker has
     * no terminator and therefore can never parse as an envelope.
     */
    fun encode(text: UiText): String = when (text) {
        // A Joined message is RUNTIME-ONLY presentation (the scope-switch
        // banner); it must never reach a durable column — failing loudly
        // here is the honest contract (silent envelope corruption is worse).
        is UiText.Joined ->
            throw IllegalStateException("UiText.Joined is runtime-only and is not durable")
        is UiText.Raw -> text.text
        is UiText.Res -> buildString {
            append(MARKER).append(text.key)
            text.args.forEach { arg ->
                append(SEP).append(
                    when (arg) {
                        is Int -> "i$arg"
                        is Long -> "l$arg"
                        is Double -> "d$arg"
                        else -> "s" + arg.toString().replace(SEP, '·')
                    }
                )
            }
            append(SEP) // the terminating separator — the collision guard
        }
    }

    /**
     * Decodes a durable string column: the envelope (only when it parses
     * FULLY — marker present, terminator present, and every field
     * well-formed) becomes [UiText.Res]; anything else — including all
     * legacy rows, any marker-leading plain text WITHOUT the terminator
     * (the collision guard), and any malformed value — becomes
     * [UiText.Raw] and renders verbatim.
     */
    fun decode(raw: String?): UiText? {
        if (raw == null) return null
        if (!raw.startsWith(MARKER)) return UiText.Raw(raw)
        // COLLISION GUARD: a genuine envelope always ends with the NUL
        // terminator; honest text that merely begins with the marker does
        // not — it decodes verbatim, marker included.
        if (!raw.endsWith(SEP)) return UiText.Raw(raw)
        val fields = raw.substring(MARKER.length, raw.length - 1).split(SEP)
        val key = fields.firstOrNull().orEmpty()
        if (key.isEmpty()) return UiText.Raw(raw)
        val args = mutableListOf<Any>()
        for (field in fields.drop(1)) {
            // STRICT: one malformed field ⇒ the whole value is NOT an
            // envelope we wrote — render the raw text verbatim (never a
            // partially-decoded message).
            when {
                field.startsWith("i") -> {
                    args += field.substring(1).toIntOrNull() ?: return decodeFallback(raw)
                }
                field.startsWith("l") -> {
                    args += field.substring(1).toLongOrNull() ?: return decodeFallback(raw)
                }
                field.startsWith("d") -> {
                    args += field.substring(1).toDoubleOrNull() ?: return decodeFallback(raw)
                }
                field.startsWith("s") -> args += field.substring(1)
                else -> return decodeFallback(raw)
            }
        }
        return UiText.Res(key, args)
    }

    private fun decodeFallback(raw: String): UiText? = UiText.Raw(raw)
}
