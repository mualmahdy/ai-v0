package com.example.presentation.ui.screens.budget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close

/**
 * ============================================================================
 * BudgetEditorSheet — the PHASE 6 focused-editor host (§6.2/§6.8)
 * ============================================================================
 *
 * The Compact form: every Budget editor (policy / pricing / FX / entitlement)
 * opens as a FULL-HEIGHT SHEET whose save button is PINNED — the single IME
 * inset consumer of the Budget screen (§8.2: the sheet content owns
 * imePadding; the parent applies NONE — no double consumption, no blank
 * strip). The focused field is brought into view by Compose's own
 * bring-into-view as the container shrinks above the keyboard; the last
 * action row never leaves the visible area.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BudgetEditorSheet(
    title: String,
    onDismiss: () -> Unit,
    onSave: (() -> Unit)? = null,
    saveLabel: String = stringResource(R.string.budget_action_save),
    saveEnabled: Boolean = true,
    /** §6.5: the action's REAL outcome (rendered where the user saved). */
    message: String? = null,
    tag: String,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    // §6.8: the editor opens at FULL HEIGHT (skipPartiallyExpanded) — the
    // fields are one focused form with the pinned action row; there is no
    // half-sheet teaser state to hide the save behind.
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(
        skipPartiallyExpanded = true
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // The sheet owns its insets EXPLICITLY (one consumer per screen):
        // M3's default sheet insets are replaced so the imePadding below
        // is the ONLY bottom-inset source of this surface.
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        modifier = Modifier.testTag(tag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
        ) {
            // ---- The sheet's fixed header ----
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 4.dp, top = 0.dp, bottom = 4.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("${tag}_close")) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_cancel),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // ---- The scrollable fields (the focused one enters the
            //      ime-padded visible window by Compose's bring-into-view) ----
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .testTag("${tag}_content"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp)
            ) {
                content()
            }

            // ---- §6.5: the action's real outcome, right above the
            //      pinned row (Created/NewVersion/Replayed/Rejected…) ----
            if (message != null) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                        .testTag("message_line")
                )
            }

            // ---- The pinned action row (never covered by the IME) ----
            Surface(
                shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    TextButton(onClick = onDismiss, modifier = Modifier.testTag("${tag}_cancel")) {
                        Text(stringResource(R.string.action_cancel))
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    if (onSave != null) {
                        Button(
                            onClick = onSave,
                            enabled = saveEnabled,
                            modifier = Modifier.testTag("${tag}_save")
                        ) {
                            Text(saveLabel)
                        }
                    }
                }
            }
        }
    }
}
