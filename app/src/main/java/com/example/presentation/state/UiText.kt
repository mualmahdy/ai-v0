package com.example.presentation.state

import com.example.domain.core.uitext.ServiceMessageCodec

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

    /**
     * PHASE 3 (R-L2): the envelope FORMAT is canonical in the domain
     * (`domain.core.uitext.ServiceMessageCodec`) — ONE implementation, so the
     * wave-2 durable columns and the R-L2 service channel are byte-identical
     * BY CONSTRUCTION. This adapter keeps the UiText-level semantics (the
     * [UiText.Raw] passthrough, the [UiText.Joined] runtime-only guard) over
     * that codec; the collision-guard/strict-decode behavior lives there.
     *
     * Encodes [text] for a durable string column: [UiText.Raw] as-is;
     * [UiText.Res] as the envelope `MARKER key [SEP arg]* SEP` where each arg
     * is type-tagged (`i`/`l`/`d`/`s`) so NUMBER args keep their numeric
     * identity (they re-enter the localized format at display time and render
     * locale digits, not frozen Latin ones). The envelope ALWAYS TERMINATES
     * with the separator — the marker-collision guard.
     */
    fun encode(text: UiText): String = when (text) {
        // A Joined message is RUNTIME-ONLY presentation (the scope-switch
        // banner); it must never reach a durable column — failing loudly
        // here is the honest contract (silent envelope corruption is worse).
        is UiText.Joined ->
            throw IllegalStateException("UiText.Joined is runtime-only and is not durable")
        is UiText.Raw -> text.text
        is UiText.Res -> ServiceMessageCodec.encode(text.key, text.args)
    }

    /**
     * Decodes a durable string column: the envelope (only when it parses
     * FULLY) becomes [UiText.Res]; anything else — including all legacy
     * rows, any marker-leading plain text WITHOUT the terminator (the
     * collision guard), and any malformed value — becomes [UiText.Raw] and
     * renders verbatim.
     */
    fun decode(raw: String?): UiText? {
        if (raw == null) return null
        val message = ServiceMessageCodec.decode(raw) ?: return UiText.Raw(raw)
        return UiText.Res(message.key, message.args)
    }
}
