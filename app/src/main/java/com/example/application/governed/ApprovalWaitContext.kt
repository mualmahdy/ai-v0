package com.example.application.governed

import com.example.domain.core.security.governance.ApprovalResolution
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Present in a tool call's coroutine when its execution may WAIT for the user's decision instead of
 * failing with NEEDS_HUMAN_APPROVAL and replaying the model's turn (contract AI-V0-SEC-SBX-02 §A6).
 * The admission requests the approval, calls [onRequested] so the surface can show it, suspends until
 * the user decides, then calls [onResolved] and continues with the very same content and run id.
 * Without this element (terminal path, legacy callers) admission keeps pausing as before.
 */
class ApprovalWaitContext(
    val onRequested: suspend (approvalId: String, prompt: String) -> Unit,
    val onResolved: suspend (approvalId: String, decision: ApprovalResolution) -> Unit
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ApprovalWaitContext>
}
