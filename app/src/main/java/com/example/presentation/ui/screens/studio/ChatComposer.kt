package com.example.presentation.ui.screens.studio

import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.core.session.ChatMode
import com.example.domain.core.session.TurnAttachment
import com.example.presentation.state.ContextWindowGauge
import com.example.presentation.state.UiText
import com.example.presentation.ui.format.uiString

/**
 * ============================================================================
 * ChatComposer — the COMMAND SURFACE of the conversation (Chat Workspace
 * Task 1 §12, CHAT CAPABILITIES Task 2 §3/§5, UI POLISH §7)
 * ============================================================================
 *
 * IME (§4A): the composer root owns the SINGLE imePadding of the screen —
 * it is the only element that must hug the area above the keyboard, and the
 * shell consumes the navigation-bar share of the insets so this padding
 * lands EXACTLY at the keyboard's top edge (no gap, no double padding).
 *
 * THE COMMAND SURFACE (§7), top to bottom:
 *  1. the ATTACHMENT DRAFTS chips row (SAF-picked, removable before send);
 *  2. the TRANSIENT context gauge — only while the conversation's context
 *     window is filling (NEAR_FULL/CRITICAL) or an execution is live;
 *  3. the INPUT ROW — [+] the SINGLE capability hub entry (attachments,
 *     search, knowledge, skills, tools, MCP… one door, frontier pattern)
 *     | the field | the VOICE placeholder (disabled with the honest
 *     reason — UNAVAILABLE ≠ HIDDEN) | Send/Stop.
 *
 * UNIFICATION HOTFIX (the duplicated capabilities entries): the composer
 * previously carried TWO entries into the same capability space — the
 * "القدرات" chip in a strip ABOVE the input row and a [+] quick-attach
 * beside the field. Both launched pickers on divergent paths and both
 * crashed the app (see the import-path hotfix). Per the frontier
 * composer pattern (Claude / ChatGPT), the [+] is now the ONE entry: it
 * always opens the categorized hub (whose rows each carry their own
 * honest availability), and the duplicated strip is gone.
 *
 * The VOICE placeholder (§3/§7): speech has NO runtime execution path in
 * this version (the provider architecture knows the service type; nothing
 * executes it). The mic is therefore VISIBLE but non-executable, at reduced
 * opacity, with the real reason in its accessibility label — never hidden,
 * never a dead button that pretends to work.
 */
@Composable
fun ChatComposer(
    value: String,
    isExecuting: Boolean,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onCancel: () -> Unit,
    onClearDraft: () -> Unit,
    modifier: Modifier = Modifier,
    /** UNIFICATION: the [+] entry — opens the capability hub (ONE door). */
    onQuickAttach: () -> Unit = {},
    /** UI POLISH §7: opens the conversation-context sheet (agent/model). */
    onOpenContext: () -> Unit = {},
    /** UI POLISH §7: the live binding the agent/model chip summarizes. */
    chatMode: ChatMode = ChatMode.QUICK_CHAT,
    selectedModelDisplayName: String? = null,
    activeAgentName: String? = null,
    /** Task-2: the staged attachment drafts (chips before send — §5). */
    attachmentDrafts: List<TurnAttachment> = emptyList(),
    /** Task-2: remove one attachment BEFORE send (§5). */
    onRemoveAttachment: (String) -> Unit = {},
    /** Task-2: honest import-in-progress marker (§5 progress state). */
    isImportingAttachment: Boolean = false,
    /**
     * FUNCTIONAL CLOSURE (§14): the attachment layer's honest error channel
     * (import failures, cleanup failures) — VISIBLE here, never swallowed.
     */
    attachmentError: UiText? = null,
    /**
     * FRONTIER CONTEXT WINDOW: the conversation's real token gauge —
     * measured usage + the governance layer's REAL remaining budget.
     * Unknown figures hide the gauge entirely (never a fabricated bar).
     */
    contextTokensUsed: Int = 0,
    contextTokensRemaining: Int = 0
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp,
        modifier = modifier
            .fillMaxWidth()
            .keyboardOverlapPadding()
            .testTag("chat_composer")
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {

            // ---- Attachment chips (§5: staged drafts, removable) ----
            if (attachmentDrafts.isNotEmpty() || isImportingAttachment) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .testTag("attachment_chips_row")
                ) {
                    items(attachmentDrafts, key = { it.id }) { attachment ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                            modifier = Modifier.testTag("attachment_chip_${attachment.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.InsertDriveFile,
                                    contentDescription = stringResource(R.string.chat_composer_attachment_cd),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = attachment.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    // CHAT FINAL CLOSURE (§13): a long filename
                                    // ellipsizes (never breaks the chips row).
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 180.dp)
                                )
                                // CHAT FINAL CLOSURE (§12 touch targets): the
                                // remove control keeps the default 48dp
                                // minimum interactive size — the previous
                                // explicit .size(24.dp) made a 14dp icon the
                                // de-facto touch target.
                                IconButton(
                                    onClick = { onRemoveAttachment(attachment.id) }
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = stringResource(
                                            R.string.chat_composer_remove_attachment_cd, attachment.name
                                        ),
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                    if (isImportingAttachment) {
                        item(key = "importing_marker") {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(12.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        stringResource(R.string.chat_composer_importing_attachment),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ---- FUNCTIONAL CLOSURE (§14): the attachment error line — an
            // import/cleanup failure is shown to the user the moment it
            // happens (it used to be set in state and never rendered).
            if (attachmentError != null) {
                // PHASE 3 (Wave 2): the import-failure line resolves at display.
                val resolvedAttachmentError = uiString(attachmentError)
                Text(
                    text = resolvedAttachmentError,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp)
                        .testTag("attachment_error_line")
                )
            }

            // ---- FUNCTIONAL CLOSURE (§15): the attachment-only hint — the
            // send stays visibly blocked WITH the honest reason (Vision is not
            // operational in this version), never a mystery disabled button.
            if (attachmentDrafts.isNotEmpty() && value.isBlank() && !isExecuting) {
                Text(
                    text = stringResource(R.string.chat_composer_attachment_only_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp)
                        .testTag("attachment_only_hint")
                )
            }

            // ---- CLOSURE §13 (Composer Redesign) + UNIFICATION HOTFIX: the
            // composer shows INPUT + PRIMARY ACTIONS permanently. The
            // duplicated "القدرات" strip is REMOVED — the [+] beside the
            // field is the single hub entry. The gauge is TRANSIENT: it
            // appears only when the window fills (NEAR_FULL/CRITICAL) or an
            // execution is live — the composer never becomes a permanent
            // control panel.
            val gaugeVisible = ContextWindowGauge
                .isKnown(contextTokensUsed, contextTokensRemaining) &&
                    (ContextWindowGauge.severity(contextTokensUsed, contextTokensRemaining) !=
                            ContextWindowGauge.Severity.NORMAL || isExecuting)
            if (gaugeVisible) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .testTag("composer_context_strip")
                ) {
                    // ---- FRONTIER CONTEXT WINDOW (TRANSIENT per §13): the honest
                    // token gauge — only while numbers exist AND the window is
                    // filling (or an execution is live); tinted by severity.
                    val severity = ContextWindowGauge.severity(contextTokensUsed, contextTokensRemaining)
                    val gaugeColor = when (severity) {
                        ContextWindowGauge.Severity.NORMAL -> MaterialTheme.colorScheme.primary
                        ContextWindowGauge.Severity.NEAR_FULL -> MaterialTheme.colorScheme.tertiary
                        ContextWindowGauge.Severity.CRITICAL -> MaterialTheme.colorScheme.error
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .testTag("context_window_gauge")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // PHASE 3 (Wave 2): the token-gauge label is [UiText].
                            ContextWindowGauge.label(contextTokensUsed, contextTokensRemaining)?.let { gaugeLabel ->
                            Text(
                                text = uiString(gaugeLabel),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LinearProgressIndicator(
                                progress = {
                                    ContextWindowGauge.fraction(contextTokensUsed, contextTokensRemaining)
                                },
                                color = gaugeColor,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .width(72.dp)
                                    .padding(top = 2.dp)
                            )
                            }
                        }
                    }
                }
            }
            // ---- §7 + UNIFICATION: the INPUT ROW — [+] hub | field | voice | send ----
            // F-09 (responsive): below 300dp the voice placeholder is dropped
            // so the field's text keeps usable width.
            BoxWithConstraints {
                val voicePlaceholderVisible = maxWidth >= 300.dp
                Row(verticalAlignment = Alignment.Bottom) {
                    // The [+] capability-hub entry (UNIFICATION HOTFIX): one door
                    // for attachments AND every conversation capability, always
                    // tappable — the hub's own rows carry the honest per-row
                    // availability + reasons (the previously gated + ALSO
                    // duplicated the hub above the field; one entry now).
                    val quickAttachDescription = stringResource(R.string.chat_composer_capabilities_cd)
                    Surface(
                        onClick = onQuickAttach,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = quickAttachDescription }
                            .testTag("btn_quick_attach")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    OutlinedTextField(
                        value = value,
                        onValueChange = onValueChange,
                        placeholder = { Text(stringResource(R.string.chat_composer_message_hint)) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                            .heightIn(max = 168.dp)
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown && event.key == Key.Enter && event.isCtrlPressed) {
                                    if (value.isNotBlank() && !isExecuting) onSend()
                                    true
                                } else if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && isExecuting) {
                                    onCancel()
                                    true
                                } else {
                                    false
                                }
                            }
                            .testTag("prompt_text_field"),
                        shape = RoundedCornerShape(16.dp),
                        maxLines = 5,
                        // PHASE 6 (§5.7 — the soft-IME action contract): the
                        // keyboard's action key SENDS, but only when the text
                        // is valid — a blank draft or a running execution
                        // never sends from the IME (no accidental send; the
                        // visible Send button stays as-is). Newline remains
                        // available on hardware Enter (below — plain Enter is
                        // not intercepted, it inserts a line break) and
                        // wherever the IME itself offers a newline key; the
                        // documented matrix lives in the P6-3 evidence.
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
                            imeAction = androidx.compose.ui.text.input.ImeAction.Send
                        ),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                            onSend = {
                                if (value.isNotBlank() && !isExecuting) onSend()
                            }
                        ),
                        // ONE trailing slot: "clear" while there is a draft,
                        // otherwise the honest voice placeholder. Keeping the
                        // mic outside cost the field 44dp on every phone.
                        trailingIcon = if (value.isNotEmpty() && !isExecuting) {
                            {
                                androidx.compose.material3.IconButton(
                                    onClick = onClearDraft,
                                    modifier = Modifier.testTag("btn_clear_draft")
                                ) {
                                    Icon(
                                        Icons.Default.DeleteSweep,
                                        contentDescription = stringResource(R.string.chat_composer_clear_draft_cd),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        } else if (voicePlaceholderVisible) {
                            {
                                // §3 UNAVAILABLE ≠ HIDDEN: no click action, the
                                // real reason in the accessibility label. It is
                                // its own semantics node, not merged into the field.
                                val voiceUnavailableDescription =
                                    stringResource(R.string.chat_composer_voice_unavailable_cd)
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .semantics(mergeDescendants = true) {
                                            contentDescription = voiceUnavailableDescription
                                        }
                                        .testTag("voice_input_placeholder")
                                ) {
                                    Icon(
                                        Icons.Default.Mic,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        } else {
                            null
                        }
                    )
                    Spacer(modifier = Modifier.width(8.dp))

                    // FUNCTIONAL CLOSURE (§15): attachment-ONLY sends are refused —
                    // Vision is not operational, so "chips without a question" is
                    // a meaningless request. The send button requires TEXT; the
                    // ViewModel enforces the same rule (defense in depth).
                    val canSend = value.isNotBlank() && !isExecuting
                    if (isExecuting) {
                        Surface(
                            onClick = onCancel,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("cancel_execution_button")
                        ) {
                            androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = stringResource(R.string.chat_composer_stop_execution_cd),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    } else {
                        Surface(
                            onClick = { if (canSend) onSend() },
                            shape = CircleShape,
                            color = if (canSend) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("execute_prompt_button")
                        ) {
                            androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Send,
                                    contentDescription = stringResource(R.string.chat_composer_send_cd),
                                    tint = if (canSend) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.outline
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Pads only by how much the keyboard REALLY covers this element. Unlike
 * imePadding(), no ancestor (bar height, ROM-inflated system bars, a window
 * resized despite adjustNothing) can book the same strip twice and leave a
 * blank above the keyboard.
 */
@Composable
private fun Modifier.keyboardOverlapPadding(): Modifier {
    val view = androidx.compose.ui.platform.LocalView.current
    val ime = WindowInsets.ime
    var bottomPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // Root (width, height) as last seen without a keyboard.
    val restingRoot = remember { intArrayOf(0, 0) }
    return this
        .onGloballyPositioned { bottomPx = (it.positionInWindow().y + it.size.height).toInt() }
        .layout { measurable, constraints ->
            val imePx = ime.getBottom(this)
            val root = view.rootView
            if (imePx == 0 || root.width != restingRoot[0]) {
                restingRoot[0] = root.width
                restingRoot[1] = root.height
            }
            val overlap = if (imePx == 0) 0 else (bottomPx - (restingRoot[1] - imePx)).coerceIn(0, imePx)
            val placeable = measurable.measure(constraints.offset(vertical = -overlap))
            layout(placeable.width, constraints.constrainHeight(placeable.height + overlap)) {
                placeable.place(0, 0)
            }
        }
}

