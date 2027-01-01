package com.example.presentation.viewmodel

import com.example.application.governed.SandboxRunCard
import com.example.application.governed.SandboxTerminalService
import com.example.domain.core.security.sandbox.SandboxRunnerDescriptor
import com.example.infrastructure.tools.SandboxRunnerTrust
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.application.extension.ExtensionManager
import com.example.domain.core.Outcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * ============================================================================
 * ExtensionsViewModel — ADR-6 slice 7 (Design Closure 2026 UI-redesign track)
 * ============================================================================
 *
 * The EXTENSIONS ECOSYSTEM (MCP servers + executable skills + plugins +
 * external integrations) left the MainViewModel per ADR-6 option-ج, with
 * its whole dependency set (extensionManager) — the Room-backed control
 * room for the whole extension surface.
 *
 * STATE: the 4 extension UiState fields (skills / plugins / mcpServers /
 * integrations) moved to this feature-owned [ExtensionsUiState] with its
 * own error + banner channels.
 *
 * BEHAVIOR (moved verbatim): the four Room-backed flow collectors (they
 * lived in MainViewModel.observeSubsystems), the honest enable/disable
 * toggles, the MCP health-check + tool discovery (PING), the MCP server
 * registration, the direct skill execution (a real [Outcome] surfaced in
 * the feature's own channels — Success into the banner, Error into the
 * snackbar channel) and the live-token integration connect.
 */
class ExtensionsViewModel(
    private val extensionManager: ExtensionManager,
    private val runnerTrust: SandboxRunnerTrust? = null,
    private val terminal: SandboxTerminalService? = null,
    private val noRunnerMessage: String = "لا يوجد مشغّل معزول متصل. أضف خادمه في «الإضافات» ثم اضغط فحص."
) : ViewModel() {

    data class ExtensionsUiState(
        /** The executable built-in skills (verified, toggleable). */
        val skills: List<com.example.domain.core.extension.SkillManifest> = emptyList(),
        /** The installed plugins. */
        val plugins: List<com.example.domain.core.extension.PluginManifest> = emptyList(),
        /** The registered MCP servers (health + discovered tools). */
        val mcpServers: List<com.example.domain.core.extension.McpServerDescriptor> = emptyList(),
        val terminalLog: String = "",
        val terminalBusy: Boolean = false,
        val terminalOpen: Boolean = false,
        /** The command waiting for the user's consent, if any. */
        val terminalApproval: SandboxTerminalService.Pending? = null,
        /** Servers the user trusted as sandbox runners. */
        val trustedRunnerIds: Set<String> = emptySet(),
        /** A runner description (and the app's probe of it) waiting for the user's trust decision. */
        val trustCandidate: RunnerCandidate? = null,
        /** What the trust check found for the sandbox path right now (shown in Studio and here). */
        val runnerStatus: RunnerStatus = RunnerStatus.Unknown,
        /** The trust records of the trusted runners, for the per-server rows. */
        val runnerRecords: Map<String, com.example.domain.core.security.sandbox.SandboxTrustRecord> = emptyMap(),
        /** The command currently running, for the cancel button and live state. */
        val terminalRun: SandboxTerminalService.RunView? = null,
        /** The last run's final state, kept so its outcome and per-limit evidence stay visible. */
        val terminalLastRun: SandboxTerminalService.RunView? = null,
        /** Why the last command was refused before anything ran (a security decision). */
        val terminalRefusal: String? = null,
        val terminalCancelling: Boolean = false,
        /** The external integrations (GitHub / Drive / Notion …). */
        val integrations: List<com.example.domain.core.extension.IntegrationDescriptor> = emptyList(),
        /** The feature's own transient diagnostic channel (local banner). */
        val diagnosticBanner: String? = null,
        /** The feature's own honest error channel (global snackbar). */
        val errorMessage: String? = null
    ) {
        /**
         * The run card of the terminal: derived on every read from the runtime state above (the
         * runner port's status of one run id, the trust check, the pending approval, the refusal),
         * never stored, so it cannot drift from what the runner is actually doing.
         */
        val terminalCard: com.example.application.governed.SandboxRunCard? get() {
            val view = terminalRun ?: terminalLastRun
            if (view == null && terminalApproval == null && terminalRefusal == null) return null
            val (trust, reason) = when (val status = runnerStatus) {
                is RunnerStatus.Available -> SandboxRunCard.Trust.VERIFIED to null
                is RunnerStatus.Rejected -> SandboxRunCard.Trust.REJECTED to status.reason
                RunnerStatus.NoRunner -> SandboxRunCard.Trust.NO_RUNNER to null
                RunnerStatus.Unknown -> SandboxRunCard.Trust.UNKNOWN to null
            }
            return com.example.application.governed.SandboxRunCards.of(
                view = view,
                runner = (runnerStatus as? RunnerStatus.Available)?.runner,
                trust = trust, trustReason = reason,
                waitingForApproval = terminalApproval != null,
                refusal = terminalRefusal,
                pendingRunId = terminalApproval?.runId
            )
        }
    }

    private val _state = MutableStateFlow(ExtensionsUiState())
    val state: StateFlow<ExtensionsUiState> = _state.asStateFlow()

    init {
        // (Moved verbatim from MainViewModel.observeSubsystems — the four
        // extension collectors were its whole remaining body after the
        // slice-3/6 extractions.)
        viewModelScope.launch {
            extensionManager.skills.collect { skills ->
                _state.update { it.copy(skills = skills) }
            }
        }
        viewModelScope.launch {
            extensionManager.plugins.collect { plugins ->
                _state.update { it.copy(plugins = plugins) }
            }
        }
        viewModelScope.launch {
            extensionManager.mcpServers.collect { servers ->
                _state.update { it.copy(mcpServers = servers) }
                refreshTrust()
            }
        }
        viewModelScope.launch {
            extensionManager.integrations.collect { integ ->
                _state.update { it.copy(integrations = integ) }
            }
        }
    }

    // --- Skills ---

    fun toggleSkill(skillId: String) {
        extensionManager.toggleSkill(skillId)
    }

    fun executeSkillDirectly(skillId: String, parameters: Map<String, Any?>) {
        viewModelScope.launch {
            when (val outcome = extensionManager.executeSkill(skillId, parameters)) {
                is Outcome.Success -> {
                    _state.update { it.copy(diagnosticBanner = outcome.value) }
                    // (ADR-6 slice 1) the sandbox listing refresh moved with
                    // the Files feature — FilesViewModel re-lists on every
                    // visit to the Files screen and on project switches, so
                    // files a skill generated appear when the user opens the
                    // explorer.
                }
                is Outcome.Error -> _state.update { it.copy(errorMessage = outcome.diagnosticMessage) }
                else -> Unit
            }
        }
    }

    // --- Plugins ---

    fun togglePlugin(pluginId: String) {
        extensionManager.togglePlugin(pluginId)
    }

    // --- MCP servers ---

    fun toggleMcpServer(serverId: String) {
        extensionManager.toggleMcpServer(serverId)
    }

    fun pingMcpServer(serverId: String) {
        viewModelScope.launch {
            val result = extensionManager.pingAndDiscoverMcpServer(serverId)
            if (result is com.example.domain.core.Outcome.Error) {
                _state.update { it.copy(errorMessage = result.diagnosticMessage) }
            }
        }
    }

    fun setMcpToken(serverId: String, token: String) {
        viewModelScope.launch {
            val result = extensionManager.setMcpToken(serverId, token)
            refreshTrust()
            if (result is com.example.domain.core.Outcome.Error) {
                _state.update { it.copy(errorMessage = result.diagnosticMessage) }
            }
        }
    }

    // --- Sandbox runner trust ---

    /** A runner the user is deciding about, with what the app observed when probing it. */
    data class RunnerCandidate(
        val serverId: String,
        val runner: SandboxRunnerDescriptor,
        val probe: com.example.infrastructure.tools.SandboxRunnerTrust.ProbeResult
    )

    /** The sandbox path's availability, as last checked. */
    sealed interface RunnerStatus {
        data object Unknown : RunnerStatus
        data object NoRunner : RunnerStatus
        data class Rejected(val reason: String) : RunnerStatus
        data class Available(
            val runner: SandboxRunnerDescriptor,
            val probe: com.example.infrastructure.tools.SandboxRunnerTrust.ProbeResult
        ) : RunnerStatus
    }

    /** Re-checks the runner now (what Studio's badge and the terminal show). */
    fun refreshRunnerStatus() {
        val trust = runnerTrust ?: return
        viewModelScope.launch {
            _state.update { it.copy(runnerStatus = statusOf(trust.resolve()), runnerRecords = recordsOf()) }
        }
    }

    private suspend fun recordsOf(): Map<String, com.example.domain.core.security.sandbox.SandboxTrustRecord> {
        val trust = runnerTrust ?: return emptyMap()
        return extensionManager.mcpServers.value.associate { it.id to trust.trustRecord(it.id) }.filterValues { it != null }
            .mapValues { it.value!! }
    }

    private fun statusOf(check: com.example.infrastructure.tools.SandboxRunnerTrust.Check): RunnerStatus = when (check) {
        is com.example.infrastructure.tools.SandboxRunnerTrust.Check.Verified -> RunnerStatus.Available(check.runner, check.probe)
        is com.example.infrastructure.tools.SandboxRunnerTrust.Check.Rejected -> RunnerStatus.Rejected(check.reason)
        com.example.infrastructure.tools.SandboxRunnerTrust.Check.None -> RunnerStatus.NoRunner
    }

    private suspend fun refreshTrust() {
        val ids = runnerTrust?.trustedServerIds() ?: return
        _state.update { it.copy(trustedRunnerIds = ids, runnerRecords = recordsOf()) }
    }

    fun requestRunnerTrust(serverId: String) {
        val trust = runnerTrust ?: return
        viewModelScope.launch {
            trust.inspect(serverId).fold(
                onSuccess = { (runner, probe) ->
                    _state.update { it.copy(trustCandidate = RunnerCandidate(serverId, runner, probe)) }
                },
                onFailure = { e -> _state.update { it.copy(errorMessage = e.message) } }
            )
        }
    }

    fun confirmRunnerTrust() {
        val candidate = _state.value.trustCandidate ?: return
        _state.update { it.copy(trustCandidate = null) }
        viewModelScope.launch {
            runnerTrust?.approve(candidate.serverId, candidate.runner)?.onFailure { e ->
                _state.update { it.copy(errorMessage = e.message) }
            }
            refreshTrust()
            refreshRunnerStatus()
        }
    }

    fun dismissRunnerTrust() {
        _state.update { it.copy(trustCandidate = null) }
    }

    fun revokeRunnerTrust(serverId: String) {
        viewModelScope.launch {
            runnerTrust?.revoke(serverId)
            refreshTrust()
        }
    }

    // --- Sandbox terminal ---

    fun openTerminal() {
        viewModelScope.launch {
            val check = runnerTrust?.resolve()
            _state.update { it.copy(runnerStatus = statusOf(check ?: SandboxRunnerTrust.Check.None)) }
            when (check) {
                is SandboxRunnerTrust.Check.Verified -> {
                    clearTerminal()
                    _state.update { it.copy(terminalOpen = true) }
                }
                is SandboxRunnerTrust.Check.Rejected -> _state.update { it.copy(errorMessage = check.reason) }
                else -> _state.update { it.copy(errorMessage = noRunnerMessage) }
            }
        }
    }

    /**
     * Stops the running command's whole process tree; the log says whether the runner confirmed it.
     * The cancel is bound to the run id of the run the card shows ([terminalRun]); a finished run,
     * a reused id or another run's id is never cancelled.
     */
    fun cancelTerminalRun() {
        val service = terminal ?: return
        val run = _state.value.terminalRun ?: return
        if (run.isTerminal) return
        _state.update { it.copy(terminalCancelling = true) }
        viewModelScope.launch {
            val confirmed = service.cancel(run.runId)
            appendTerminal(if (confirmed) "[طُلب إلغاء التشغيل ${run.runId}]" else "! تعذّر طلب إلغاء التشغيل ${run.runId}.")
        }
    }

    fun closeTerminal() {
        val pending = _state.value.terminalApproval
        _state.update { it.copy(terminalOpen = false, terminalApproval = null, terminalRun = null, terminalLastRun = null, terminalRefusal = null, terminalCancelling = false) }
        viewModelScope.launch {
            pending?.let { terminal?.dismiss(it) }
            terminal?.close()
        }
    }

    /** [files]: workspace paths separated by commas or new lines. */
    fun runTerminalCommand(command: String, files: String) {
        val service = terminal ?: return
        if (command.isBlank() || _state.value.terminalBusy || _state.value.terminalApproval != null) return
        _state.update { it.copy(terminalBusy = true, terminalLog = it.terminalLog + "$ $command\n", terminalRefusal = null, terminalLastRun = null) }
        val paths = files.split(',', '\n', '،').map { it.trim() }.filter { it.isNotEmpty() }
        viewModelScope.launch {
            when (val step = service.prepare(command, paths)) {
                is SandboxTerminalService.Step.NeedsApproval ->
                    _state.update { it.copy(terminalBusy = false, terminalApproval = step.pending) }
                is SandboxTerminalService.Step.Output -> {
                    _state.update { it.copy(terminalRefusal = service.lastRefusal()) }
                    appendTerminal(step.text)
                }
            }
        }
    }

    fun approveTerminalCommand() {
        val service = terminal ?: return
        val pending = _state.value.terminalApproval ?: return
        _state.update { it.copy(terminalApproval = null, terminalBusy = true, terminalCancelling = false) }
        viewModelScope.launch {
            // The run id is known from the approval; its live state feeds the cancel button.
            val started = System.currentTimeMillis()
            val watcher = launch {
                while (isActive) {
                    service.status(pending.runId ?: return@launch)?.let { view ->
                        // A finished run leaves the live slot and stays as the last run's final state.
                        _state.update { it.copy(terminalRun = if (view.isTerminal) null else view, terminalLastRun = if (view.isTerminal) view else it.terminalLastRun) }
                    } ?: _state.update { it.copy(terminalRun = SandboxTerminalService.RunView(pending.runId.orEmpty(), "SUBMITTED", started, null, null, emptyList())) }
                    delay(400)
                }
            }
            try {
                appendTerminal(service.confirm(pending))
            } finally {
                watcher.cancel()
                val final = pending.runId?.let { service.status(it) }
                _state.update {
                    it.copy(
                        terminalRun = null, terminalCancelling = false,
                        terminalLastRun = final?.takeIf { v -> v.isTerminal } ?: it.terminalLastRun,
                        terminalRefusal = service.lastRefusal()
                    )
                }
            }
        }
    }

    fun rejectTerminalCommand() {
        val pending = _state.value.terminalApproval ?: return
        _state.update { it.copy(terminalApproval = null) }
        viewModelScope.launch {
            terminal?.dismiss(pending)
            appendTerminal("! رُفض التنفيذ.")
        }
    }

    private fun appendTerminal(text: String) {
        _state.update { it.copy(terminalBusy = false, terminalLog = (it.terminalLog + text + "\n").takeLast(20_000)) }
    }

    fun clearTerminal() {
        _state.update { it.copy(terminalLog = "") }
    }

    fun registerMcpServer(name: String, endpointUri: String) {
        extensionManager.registerNewMcpServer(name, endpointUri)
    }

    // --- Integrations ---

    fun connectIntegration(integrationId: String, token: String) {
        viewModelScope.launch {
            extensionManager.verifyAndConnectIntegration(integrationId, token)
        }
    }

    /** Clears the feature's honest error channel (after the global snackbar). */
    fun clearErrorMessage() {
        _state.update { it.copy(errorMessage = null) }
    }

    /** Dismisses the feature's transient local diagnostic banner. */
    fun dismissDiagnosticBanner() {
        _state.update { it.copy(diagnosticBanner = null) }
    }
}
