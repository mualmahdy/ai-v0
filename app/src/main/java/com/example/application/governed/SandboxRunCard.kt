package com.example.application.governed

import com.example.domain.core.security.sandbox.SandboxProtocol
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.FailureCause
import com.example.domain.ports.execution.IsolatedExecutionRunnerPort.RunState

/**
 * What a surface shows about ONE sandbox run. Nothing in a card is assumed: every field is derived
 * from runtime state — the runner port's status for exactly one run id, the trust check's latest
 * verdict and the toolchain's own refusal text. A limit is shown as "verified" only when the runner
 * verified it on THIS run; "configured" means armed but not exercised; anything else is "unavailable".
 *
 * Surfaces: the sandbox terminal (a strip above the log with the per-run cancel button) and the
 * chat's tool result footer ([summary]).
 */
data class SandboxRunCard(
    /** The run this card describes; null while the approval that will create the run is still pending. */
    val runId: String?,
    /** [SandboxRunCards.EXTERNAL] (an isolated external runner) or [SandboxRunCards.UNAVAILABLE]. */
    val runnerType: String,
    val runnerId: String?,
    /** The isolation backend the runner declared (e.g. "bubblewrap 0.13.1"). */
    val backend: String?,
    val trust: Trust,
    /** Why the runner is not trusted, when it is not. */
    val trustReason: String?,
    val phase: Phase,
    val startedAtEpochMs: Long?,
    val completedAtEpochMs: Long?,
    val exitCode: Int?,
    val outputFiles: List<String>,
    /** Per limit: what was requested against what the runner verified for this run. */
    val limits: List<LimitView>,
    /** Limits the runner stopped the command for. */
    val limitHits: List<String>,
    /** The refusal, failure or connection text as the runtime reported it. */
    val reason: String?,
    val failureCause: FailureCause?
) {
    enum class Phase {
        WAITING_APPROVAL, SUBMITTED, RUNNING, CANCELLING, FINISHED, FAILED, TIMED_OUT, CANCELLED, REFUSED, UNKNOWN;

        val isTerminal: Boolean
            get() = this == FINISHED || this == FAILED || this == TIMED_OUT || this == CANCELLED || this == REFUSED

        /** A cancel can be sent only for a run that is live under this exact run id. */
        val canCancel: Boolean get() = this == SUBMITTED || this == RUNNING
    }

    enum class Trust { VERIFIED, REJECTED, NO_RUNNER, UNKNOWN }

    /** One limit: [state] is the runner's own evidence state (verified / configured / requested / unavailable). */
    data class LimitView(val limit: String, val mechanism: String?, val state: String, val requested: String?, val verified: String?)

    /** True when the runner reported evidence for every required limit (no row is a placeholder). */
    val limitsComplete: Boolean get() = limits.none { it.mechanism == null && it.state == "unavailable" && it.requested == null }
}

object SandboxRunCards {
    const val EXTERNAL = "external-sandbox-runner"
    const val UNAVAILABLE = "unavailable"
    const val VERIFIED = "verified"
    const val CONFIGURED = "configured"

    /**
     * Builds the card of one run.
     * @param view the runner port's status of the run id in question (null: no such run here).
     * @param runner the runner the trust check verified right now (null: none verified).
     * @param waitingForApproval the command is still waiting for the user's consent.
     * @param refusal the toolchain's pre-execution refusal text, if it refused this command.
     */
    fun of(
        view: SandboxTerminalService.RunView?,
        runner: com.example.domain.core.security.sandbox.SandboxRunnerDescriptor?,
        trust: SandboxRunCard.Trust,
        trustReason: String?,
        waitingForApproval: Boolean,
        refusal: String? = null,
        /** The run id the pending approval is bound to (the card shows it before the run exists). */
        pendingRunId: String? = null
    ): SandboxRunCard {
        val state = view?.let { RunState.values().firstOrNull { s -> s.name == it.state } }
        val phase = when {
            state != null -> when (state) {
                RunState.SUBMITTED -> SandboxRunCard.Phase.SUBMITTED
                RunState.RUNNING -> SandboxRunCard.Phase.RUNNING
                RunState.CANCEL_REQUESTED -> SandboxRunCard.Phase.CANCELLING
                RunState.COMPLETED -> SandboxRunCard.Phase.FINISHED
                RunState.FAILED -> SandboxRunCard.Phase.FAILED
                RunState.TIMED_OUT -> SandboxRunCard.Phase.TIMED_OUT
                RunState.CANCELLED -> SandboxRunCard.Phase.CANCELLED
            }
            waitingForApproval -> SandboxRunCard.Phase.WAITING_APPROVAL
            refusal != null -> SandboxRunCard.Phase.REFUSED
            else -> SandboxRunCard.Phase.UNKNOWN
        }
        val external = view?.runnerId != null || runner != null
        val reported = view?.evidence.orEmpty().map {
            SandboxRunCard.LimitView(it.limit, it.mechanism, it.state, it.requested, it.verified)
        }
        // A required limit without evidence is shown as exactly that — never dropped from the card.
        val limits = SandboxProtocol.REQUIRED_ENFORCEMENT.sorted().map { required ->
            reported.firstOrNull { it.limit == required }
                ?: SandboxRunCard.LimitView(required, null, "unavailable", null, null)
        } + reported.filter { it.limit !in SandboxProtocol.REQUIRED_ENFORCEMENT }
        val reason = when {
            view?.reason != null -> view.reason
            phase == SandboxRunCard.Phase.REFUSED -> refusal
            else -> null
        }
        return SandboxRunCard(
            runId = view?.runId ?: pendingRunId?.takeIf { phase == SandboxRunCard.Phase.WAITING_APPROVAL },
            runnerType = if (external) EXTERNAL else UNAVAILABLE,
            runnerId = view?.runnerId ?: runner?.runnerId,
            backend = view?.backend ?: runner?.let { "${it.backendName} ${it.backendVersion}" },
            trust = trust,
            trustReason = trustReason,
            phase = phase,
            startedAtEpochMs = view?.startedAtEpochMs,
            completedAtEpochMs = view?.completedAtEpochMs,
            exitCode = view?.exitCode,
            outputFiles = view?.outputFiles.orEmpty(),
            limits = limits,
            limitHits = view?.limitHits.orEmpty(),
            reason = reason,
            failureCause = view?.failureCause
        )
    }

    /** The one-word verdict for a limit row, in the UI language. */
    fun limitVerdict(limit: SandboxRunCard.LimitView): String = when (limit.state) {
        VERIFIED -> "مُؤكَّد"
        CONFIGURED -> "مُهيأ (لم يُختبر في هذا التشغيل)"
        "requested" -> "مطلوب فقط"
        else -> "غير متاح"
    }

    /** Why a run is not usable, as a short line; null while nothing is wrong. */
    fun problem(card: SandboxRunCard): String? = when {
        card.trust == SandboxRunCard.Trust.REJECTED -> "المشغّل غير موثوق: ${card.trustReason}"
        card.trust == SandboxRunCard.Trust.NO_RUNNER -> "لا يوجد مشغّل معزول موثوق"
        card.failureCause == FailureCause.CONNECTION_LOST -> "انقطع الاتصال بالمشغّل: ${card.reason}"
        card.failureCause == FailureCause.RUNNER_REFUSED -> "رفض المشغّل التنفيذ: ${card.reason}"
        card.failureCause == FailureCause.CANCEL_UNCONFIRMED -> "لم يُؤكَّد توقف العمليات: ${card.reason}"
        card.phase == SandboxRunCard.Phase.REFUSED -> "رُفض التشغيل: ${card.reason}"
        card.phase == SandboxRunCard.Phase.TIMED_OUT -> "انتهت مهلة التشغيل"
        else -> null
    }

    /** Compact text for the chat's tool-result footer: runner, phase and every required limit's verdict. */
    fun summary(card: SandboxRunCard): String {
        val head = "المشغّل: ${card.runnerType}" +
            (card.backend?.let { " ($it)" } ?: "") + " — " +
            (if (card.trust == SandboxRunCard.Trust.VERIFIED) "موثّق ومفحوص" else "غير موثوق") + " — الحالة: ${card.phase}"
        val reported = card.limits.any { it.state != "unavailable" || it.mechanism != null }
        val limits = if (!reported) "لم يبلغ المشغّل عن أي دليل على الحدود لهذا التشغيل" else card.limits.joinToString(" · ") { l ->
            val value = l.verified ?: l.requested
            "${l.limit}: " + (if (l.state == VERIFIED) "✓" else limitVerdict(l)) + (value?.let { " ($it)" } ?: "")
        }
        return head + "\nالحدود (ما أبلغ المشغّل به لهذا التشغيل): " + limits
    }
}
