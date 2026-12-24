package com.example.domain.core.uitext

/**
 * ============================================================================
 * ServiceMessageCodec — the canonical PHASE-3 durable message envelope
 * (D-16; R-L2: the service-layer channel)
 * ============================================================================
 *
 * ONE canonical ENVELOPE format for user-facing messages that ANY layer
 * writes into an existing String column: a stable string-resource key plus
 * type-tagged positional arguments — `MARKER key [SEP arg]* SEP`.
 *
 * R-L2 layering: application/infrastructure services (batch 1:
 * EncryptedSecretStorageAdapter; the follow-up batches: ProjectPackageService
 * and the ExecutionService user-facing channel) carry resource-keyed messages
 * WITHOUT any presentation dependency — they call [encode] with plain
 * values. The presentation-side value type
 * (com.example.presentation.state.UiText) and its UiTextCodec adapter
 * delegate to THIS codec, so there is exactly ONE envelope implementation —
 * byte-identical everywhere by construction, not by convention.
 *
 * The envelope rules (the wave-2 mechanism, now canonical):
 *  - the marker "@@uires@@" cannot occur in honest user/tool text;
 *  - every envelope TERMINATES with the NUL separator — plain text that
 *    merely begins with the marker never parses (the collision guard);
 *  - number arguments keep their numeric identity (i/l/d type tags) so they
 *    re-enter the localized format at DISPLAY time and render locale digits,
 *    not frozen Latin ones;
 *  - decoding is STRICT: one malformed field means the value was never an
 *    envelope we wrote — it renders verbatim, never partially decoded.
 *
 * Pure Kotlin — no Android API (JVM-testable as-is).
 */
data class ServiceMessage(val key: String, val args: List<Any> = emptyList())

object ServiceMessageCodec {

    /** Envelope marker — impossible in honest user/tool text. */
    const val ENVELOPE_MARKER = "@@uires@@"

    /** Field separator inside the envelope. */
    private const val SEP = '\u0000'

    fun encode(key: String, args: List<Any> = emptyList()): String = buildString {
        append(ENVELOPE_MARKER).append(key)
        args.forEach { arg ->
            append(SEP).append(
                when (arg) {
                    is Int -> "i$arg"
                    is Long -> "l$arg"
                    is Double -> "d$arg"
                    is String -> "s" + arg.replace(SEP, '·')
                    else -> "s" + arg.toString().replace(SEP, '·')
                }
            )
        }
        append(SEP) // the terminating separator — the collision guard
    }

    /**
     * Decodes a durable string column: the envelope (only when it parses
     * FULLY — marker present, terminator present, and every field
     * well-formed) becomes [ServiceMessage]; anything else — including all
     * legacy rows, any marker-leading plain text WITHOUT the terminator
     * (the collision guard), and any malformed value — is null, and the
     * caller renders the raw text verbatim.
     */
    fun decode(raw: String?): ServiceMessage? {
        if (raw == null) return null
        if (!raw.startsWith(ENVELOPE_MARKER)) return null
        // COLLISION GUARD: a genuine envelope always ends with the NUL
        // terminator; honest text that merely begins with the marker does
        // not — it renders verbatim, marker included.
        if (!raw.endsWith(SEP.toString())) return null
        val fields = raw.substring(ENVELOPE_MARKER.length, raw.length - 1).split(SEP)
        val key = fields.firstOrNull().orEmpty()
        if (key.isEmpty()) return null
        val args = mutableListOf<Any>()
        for (field in fields.drop(1)) {
            // STRICT: one malformed field means the whole value is NOT an
            // envelope we wrote — never a partially-decoded message.
            when {
                field.startsWith("i") -> args += field.substring(1).toIntOrNull() ?: return null
                field.startsWith("l") -> args += field.substring(1).toLongOrNull() ?: return null
                field.startsWith("d") -> args += field.substring(1).toDoubleOrNull() ?: return null
                field.startsWith("s") -> args += field.substring(1)
                else -> return null
            }
        }
        return ServiceMessage(key, args)
    }

    /**
     * A decoded envelope SPAN inside a longer string (PHASE 3, R-L2 batch
     * 2): the user-facing surfaces COMPOSE envelope-carrying messages —
     * the import report joins ("[CODE] @@uires@@…"), the verify wrapper
     * ("… (…@@uires@@…)", …) — so the display seam must resolve every
     * well-formed envelope EMBEDDED in text, not only a whole-value one.
     *
     * The greedy walk: the key runs to the first NUL after the marker;
     * each following NUL group that starts with a type tag (i/l/d/s) is
     * consumed as an argument; the FIRST group that does not (or the end
     * of the NUL chain) marks the previous NUL as the terminator. This is
     * unambiguous for every real shape, including two envelopes touching
     * with no separator ("@@uires@@k1\u0000@@uires@@s_key\u0000" — the
     * second marker's key is not a typed field, so the first envelope
     * ends at its own terminator).
     *
     * A group that STARTS with a type tag but does not parse (e.g. "ix")
     * invalidates the span at that marker entirely (strictness preserved:
     * never a partially-decoded message).
     *
     * Returns the next well-formed span at/after [from] — the message
     * with its start/end indexes — or null when none exists (the caller
     * renders the rest verbatim).
     */
    data class DecodedSpan(val message: ServiceMessage, val start: Int, val end: Int)

    fun decodeSpan(text: String, from: Int = 0): DecodedSpan? {
        var markerAt = text.indexOf(ENVELOPE_MARKER, from)
        while (markerAt >= 0) {
            decodeSpanAt(text, markerAt)?.let { return it }
            markerAt = text.indexOf(ENVELOPE_MARKER, markerAt + 1)
        }
        return null
    }

    private fun decodeSpanAt(text: String, markerAt: Int): DecodedSpan? {
        val keyStart = markerAt + ENVELOPE_MARKER.length
        val keyEnd = text.indexOf(SEP, keyStart)
        if (keyEnd < 0) return null // no NUL chain at all — a bare mention
        val key = text.substring(keyStart, keyEnd)
        if (key.isEmpty()) return null
        val args = mutableListOf<Any>()
        var terminator = keyEnd
        var fieldStart = keyEnd + 1
        while (true) {
            val next = text.indexOf(SEP, fieldStart)
            if (next < 0) break // the NUL chain ended — `terminator` is final
            val field = text.substring(fieldStart, next)
            when {
                field.startsWith("i") ->
                    args += field.substring(1).toIntOrNull() ?: return null
                field.startsWith("l") ->
                    args += field.substring(1).toLongOrNull() ?: return null
                field.startsWith("d") ->
                    args += field.substring(1).toDoubleOrNull() ?: return null
                field.startsWith("s") -> args += field.substring(1)
                else -> return DecodedSpan(ServiceMessage(key, args), markerAt, terminator + 1)
            }
            terminator = next
            fieldStart = next + 1
        }
        return DecodedSpan(ServiceMessage(key, args), markerAt, terminator + 1)
    }
}
