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
 */
@Composable
fun uiString(text: UiText): String = when (text) {
    is UiText.Raw -> text.text
    is UiText.Joined -> text.parts.map { uiString(it) }.joinToString(" ")
    is UiText.Res -> {
        val id = uiTextResourceId(text.key)
        if (id == 0) text.key
        else if (text.args.isEmpty()) stringResource(id)
        else stringResource(id, *text.args.toTypedArray())
    }
}

/** Non-composable resolution (snackbars/effects that hold a [Context]). */
fun uiString(context: Context, text: UiText): String = when (text) {
    is UiText.Raw -> text.text
    is UiText.Joined -> text.parts.joinToString(" ") { uiString(context, it) }
    is UiText.Res -> {
        val id = uiTextResourceId(text.key)
        if (id == 0) text.key
        else if (text.args.isEmpty()) context.getString(id)
        else context.getString(id, *text.args.toTypedArray())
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
 *  - a marker merely MENTIONED inside honest text (never envelope-shaped)
 *    renders verbatim — the codec's collision guard decides, not this seam.
 */
fun uiStringDecoded(context: Context, text: String): String {
    val at = text.indexOf(ServiceMessageCodec.ENVELOPE_MARKER)
    if (at < 0) return text
    val message = ServiceMessageCodec.decode(text.substring(at)) ?: return text
    return text.take(at) + uiString(context, UiText.Res(message.key, message.args))
}

/** Composable variant of [uiStringDecoded] (render sites in composition). */
@Composable
fun uiStringDecoded(text: String): String {
    val at = text.indexOf(ServiceMessageCodec.ENVELOPE_MARKER)
    if (at < 0) return text
    val message = ServiceMessageCodec.decode(text.substring(at)) ?: return text
    return text.take(at) + uiString(UiText.Res(message.key, message.args))
}
