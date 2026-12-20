package com.example.presentation.ui.format

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.example.domain.core.uitext.ServiceMessageCodec
import com.example.presentation.state.UiText

/**
 * ============================================================================
 * LocalizedText — the PHASE-3 resolution seam for [UiText] (D-16, Wave 2:
 * the ViewModel/UI-state layer)
 * ============================================================================
 *
 * Presentation-layer ONLY resolution of the resource-keyed messages that
 * ViewModels/state holders carry. The resource key resolves through a
 * once-built NAME→ID map over the merged `R.string` table (resource Ints
 * are not stable across builds; the stable name is the durable identity —
 * see UiText for the contract). ViewModels and Domain logic NEVER call into
 * this file: the composable/Context paths below run exclusively at render
 * sites, exactly the "resolve at display" seam the Phase-3 wave-2 plan
 * prescribed.
 */
private val keyToId: Map<String, Int> by lazy {
    val map = mutableMapOf<String, Int>()
    com.example.R.string::class.java.fields.forEach { field ->
        runCatching { field.getInt(null) }.onSuccess { id ->
            map[field.name] = id
        }
    }
    map
}

/** The merged-table id for a UiText key, or 0 when absent (the fallback below guards it). */
internal fun uiTextResourceId(key: String): Int = keyToId[key] ?: 0

/**
 * Resolves [text] inside composition: [UiText.Raw] verbatim; [UiText.Res]
 * through the SAME string resources the rest of the UI uses, so the message
 * follows the effective display locale (including its digit system). A key
 * absent from the table (e.g. a durable row from a future removed resource)
 * degrades honestly to the key text — never a crash, never fabricated blank.
 *
 * PHASE 3 (R-L2 batch 2): a STRING argument may carry a nested service
 * envelope (the composed transfer reports — the verify wrapper passes the
 * inner failure's envelope as its detail argument); such an argument
 * resolves through [uiStringDecoded] here, at the display boundary. A
 * plain string argument passes through untouched (the codec's collision
 * guard decides what is an envelope — never the format call itself).
 *
 * PHASE 3 (FINAL COMPLETION WAVE): a [UiText.Raw] value may likewise carry
 * a service envelope — the final wave's ViewModel channels pass SERVICE
 * messages (the connect wizard's steps/results, the validators' connection
 * tests, the control plane's probe errors) through as Raw alongside their
 * own [UiText.Res] literals. Such a Raw resolves through [uiStringDecoded]
 * at the display boundary — exactly the nested-argument discipline above,
 * applied to the value itself; a plain Raw (user content, exception text,
 * legacy service strings) still renders VERBATIM, untouched.
 */
@Composable
fun uiString(text: UiText): String = when (text) {
    is UiText.Raw ->
        if (text.text.contains(ServiceMessageCodec.ENVELOPE_MARKER)) {
            uiStringDecoded(text.text)
        } else {
            text.text
        }
    is UiText.Joined -> text.parts.map { uiString(it) }.joinToString(" ")
    is UiText.Res -> {
        val id = uiTextResourceId(text.key)
        if (id == 0) text.key
        else if (text.args.isEmpty()) stringResource(id)
        else stringResource(id, *text.args.map { resolveArg(it) }.toTypedArray())
    }
}

@Composable
private fun resolveArg(arg: Any): Any =
    if (arg is String && arg.contains(ServiceMessageCodec.ENVELOPE_MARKER)) {
        uiStringDecoded(arg)
    } else arg

private fun resolveArg(context: Context, arg: Any): Any =
    if (arg is String && arg.contains(ServiceMessageCodec.ENVELOPE_MARKER)) {
        uiStringDecoded(context, arg)
    } else arg

/** Non-composable resolution (snackbars/effects that hold a [Context]). */
fun uiString(context: Context, text: UiText): String = when (text) {
    // PHASE 3 (FINAL COMPLETION WAVE): a Raw may carry a service envelope
    // (the final wave's service pass-through channels) — resolve it here;
    // a plain Raw renders verbatim (the codec's collision guard decides).
    is UiText.Raw ->
        if (text.text.contains(ServiceMessageCodec.ENVELOPE_MARKER)) {
            uiStringDecoded(context, text.text)
        } else {
            text.text
        }
    is UiText.Joined -> text.parts.joinToString(" ") { uiString(context, it) }
    is UiText.Res -> {
        val id = uiTextResourceId(text.key)
        if (id == 0) text.key
        else if (text.args.isEmpty()) context.getString(id)
        else context.getString(id, *text.args.map { resolveArg(context, it) }.toTypedArray())
    }
}

/**
 * PHASE 3 (R-L2 — the service-layer channel): resolves a message a SERVICE
 * produced through the durable envelope (ServiceMessageCodec.encode of a
 * stable resource key) — the service wrote ONLY the value; this seam is
 * where it becomes user-facing text.
 *
 *  - a plain/legacy value renders verbatim (no marker: untouched text);
 *  - a PURE envelope resolves against the display locale;
 *  - a machine prefix + envelope tail ("[CODE] @@uires@@…", the shape the
 *    transfer/import reports compose) keeps its prefix and resolves the
 *    localized tail;
 *  - an envelope EMBEDDED mid-string (the import report's joined details,
 *    the verify wrapper "… (…)") resolves in place — every well-formed
 *    span resolves, the surrounding composed text stays verbatim;
 *  - a marker merely MENTIONED inside honest text (never envelope-shaped)
 *    renders verbatim — the codec's collision guard decides, not this seam.
 */
fun uiStringDecoded(context: Context, text: String): String {
    if (!text.contains(ServiceMessageCodec.ENVELOPE_MARKER)) return text
    val sb = StringBuilder()
    var from = 0
    while (from < text.length) {
        val span = ServiceMessageCodec.decodeSpan(text, from)
        if (span == null) {
            sb.append(text, from, text.length)
            break
        }
        sb.append(text, from, span.start)
        sb.append(uiString(context, UiText.Res(span.message.key, span.message.args)))
        from = span.end
    }
    return sb.toString()
}

/** Composable variant of [uiStringDecoded] (render sites in composition). */
@Composable
fun uiStringDecoded(text: String): String {
    if (!text.contains(ServiceMessageCodec.ENVELOPE_MARKER)) return text
    val sb = StringBuilder()
    var from = 0
    while (from < text.length) {
        val span = ServiceMessageCodec.decodeSpan(text, from)
        if (span == null) {
            sb.append(text, from, text.length)
            break
        }
        sb.append(text, from, span.start)
        sb.append(uiString(UiText.Res(span.message.key, span.message.args)))
        from = span.end
    }
    return sb.toString()
}
