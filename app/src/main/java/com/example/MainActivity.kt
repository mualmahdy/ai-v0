package com.example

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.LayoutDirection
import androidx.fragment.app.FragmentActivity
import com.example.R
import com.example.application.language.AppLanguageController
import com.example.domain.core.ui.AppLocaleResolver
import com.example.presentation.di.AppContainer
import com.example.presentation.di.ActivityViewModelFactory
import com.example.presentation.di.AgentsViewModelFactory
import com.example.presentation.di.ExtensionsViewModelFactory
import com.example.presentation.di.FilesViewModelFactory
import com.example.presentation.di.GovernanceViewModelFactory
import com.example.presentation.di.KnowledgeViewModelFactory
import com.example.presentation.di.MainViewModelFactory
import com.example.presentation.di.ProvidersViewModelFactory
import com.example.presentation.di.ProjectsViewModelFactory
import com.example.presentation.di.RadarViewModelFactory
import com.example.presentation.di.DecisionViewModelFactory
import com.example.presentation.di.ChatCapabilitiesViewModelFactory
import com.example.presentation.di.SessionsViewModelFactory
import com.example.presentation.di.SettingsViewModelFactory
import com.example.presentation.di.StudioViewModelFactory
import com.example.presentation.di.TasksViewModelFactory
import com.example.presentation.di.WorkflowsViewModelFactory
import com.example.presentation.ui.MainAppScreen
import com.example.presentation.ui.format.LocalAppDisplayLocale
import com.example.presentation.ui.screens.applock.AppLockGate
import com.example.presentation.viewmodel.ActivityViewModel
import com.example.presentation.viewmodel.AgentsViewModel
import com.example.presentation.viewmodel.ExtensionsViewModel
import com.example.presentation.viewmodel.FilesViewModel
import com.example.presentation.viewmodel.GovernanceViewModel
import com.example.presentation.viewmodel.KnowledgeViewModel
import com.example.presentation.viewmodel.MainViewModel
import com.example.presentation.viewmodel.ProvidersViewModel
import com.example.presentation.viewmodel.ProjectsViewModel
import com.example.presentation.viewmodel.RadarViewModel
import com.example.presentation.viewmodel.DecisionViewModel
import com.example.presentation.viewmodel.WorkflowsViewModel
import com.example.presentation.viewmodel.SessionsViewModel
import com.example.presentation.viewmodel.SettingsViewModel
import com.example.presentation.viewmodel.StudioSignal
import com.example.presentation.viewmodel.ChatCapabilitiesViewModel
import com.example.presentation.viewmodel.StudioViewModel
import com.example.presentation.viewmodel.TasksViewModel
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.workspaceTypography
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * APP LOCK (backend) — the Activity is a THIN platform adapter: it forwards
 * lifecycle transitions to [AppContainer.appLockService] and shows the SYSTEM
 * authentication prompt through [AppContainer.appLockAuthenticator]. NO
 * policy logic, timeout arithmetic, persistence, or security decisions live
 * here (they belong to the service/adapter). FragmentActivity because the
 * official androidx BiometricPrompt requires a fragment host — a real
 * technical constraint of the platform prompt, not an architecture change.
 */
class MainActivity : FragmentActivity() {

    // STEP 1 FINAL STABILIZATION (Workstream A) — the Activity no longer OWNS
    // the container: it BORROWS the process-wide one from AiV0Application.
    // The old `AppContainer(applicationContext)` built a NEW container (and
    // with it NEW theme/privacy DataStores) for every Activity instance, so
    // any recreation (rotation, config change, don't-keep-activities, the
    // connected-test suite's per-test MainActivity) crashed the second
    // instance's onCreate with androidx.datastore's
    // "There are multiple DataStores active for the same file" — the first
    // container's DataStore scope was never cancelled, so the file stayed
    // registered process-wide. One process = one container = one DataStore
    // owner per file; recreating this Activity now borrows the SAME instance
    // and destroying it closes nothing.
    private val appContainer: AppContainer by lazy {
        (application as AiV0Application).appContainer
    }

    // STEP 2 (navigation modes, D-14): the navigation policy store — borrowed
    // from the Application exactly like the container (process lifetime, one
    // DataStore owner per file; never an Activity-owned store — the
    // Workstream A rule). See AiV0Application.navigationSettings.
    private val navigationSettings by lazy {
        (application as AiV0Application).navigationSettings
    }

    // PHASE 3 (D-16 / OD-05): the app-language application controller —
    // borrowed from the Application exactly like the container and the
    // navigation store (process lifetime; the Application owns the
    // controller AND the policy store — never an Activity-owned store;
    // the same Workstream A rule). The controller owns the per-API
    // mechanism: on 33+ the OFFICIAL per-app language (framework
    // LocaleManager — OS-persisted, auto-recreate), on 24–32 the
    // documented compat path (the process-owned policy store +
    // attachBaseContext wrapping below + caller recreate). See
    // AiV0Application.appLanguageController.
    private val appLanguageController by lazy {
        (application as AiV0Application).appLanguageController
    }

    // ------------------------------------------------------------------
    // PHASE 3 (D-16 / OD-05) — the language policy's attach-time
    // application (the API 24–32 compat path). On API 33+ the framework
    // applies the per-app locales to the Activity configuration itself
    // (the official mechanism — this override is a pass-through there).
    // On API 24–32 the process-owned policy store is the persisted
    // choice; the ONE deterministic resolution rule
    // (AppLocaleResolver.effectiveLocale) turns policy + device locales
    // into the effective UI locale, applied here by wrapping the base
    // configuration BEFORE any composition — the same one-time
    // blocking-read precedent as the screenshot-protection flag in
    // onCreate (DataStore caches the file after the first read, so a
    // recreation pays no I/O). The choice therefore survives restarts on
    // EVERY supported API level; MainActivity's inheritance
    // (FragmentActivity — BiometricPrompt's fragment host) and the
    // AppLock mechanism are untouched (the binding D-16 constraint).
    // ------------------------------------------------------------------
    override fun attachBaseContext(newBase: Context) {
        val base = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val preference = AppLanguageController.from(newBase).blockingCurrentPreference()
            val effective = AppLocaleResolver.effectiveLocale(
                preference,
                deviceLocaleLanguagesOf(newBase)
            )
            val currentFirst = newBase.resources.configuration.locales.get(0)
            if (currentFirst != null &&
                currentFirst.language.equals(effective.language, ignoreCase = true)
            ) {
                newBase // already the effective locale — no wrap needed
            } else {
                val config = Configuration(newBase.resources.configuration)
                config.setLocale(effective)
                newBase.createConfigurationContext(config)
            }
        } else {
            newBase
        }
        super.attachBaseContext(base)
    }

    /** The configuration's locale languages, resolution-priority-ordered. */
    private fun deviceLocaleLanguagesOf(context: Context): List<String> {
        val locales = context.resources.configuration.locales
        return (0 until locales.size()).mapNotNull { index ->
            locales.get(index)?.language
        }
    }

    private val viewModel: MainViewModel by viewModels {
        MainViewModelFactory(appContainer)
    }

    // GAP-11 (Design Closure 2026): the tasks feature ViewModel — the
    // resumable-task board lives in its OWN feature VM (ADR-6 freeze on
    // growing MainViewModel).
    private val tasksViewModel: TasksViewModel by viewModels {
        TasksViewModelFactory(appContainer)
    }

    // ADR-6 slice 1 (Design Closure 2026 UI-redesign track): the FILES and
    // SETTINGS feature ViewModels — the sandbox explorer and the workspace
    // manager left the MainViewModel (same freeze rule).
    private val filesViewModel: FilesViewModel by viewModels {
        FilesViewModelFactory(appContainer)
    }

    private val settingsViewModel: SettingsViewModel by viewModels {
        SettingsViewModelFactory(appContainer)
    }

    // ADR-6 SLICE 2 (Design Closure 2026 UI-redesign track): the STUDIO and
    // SESSIONS feature ViewModels — the conversation runtime and the
    // durable-session registry left the MainViewModel (same freeze rule).
    // The per-Activity studio signal bus connects them: StudioViewModel
    // emits cross-feature projections (execution events, session policy
    // changes); MainViewModel collects them into their display mirrors.
    private val studioSignalBus = MutableSharedFlow<StudioSignal>(extraBufferCapacity = 256)

    private val studioViewModel: StudioViewModel by viewModels {
        StudioViewModelFactory(appContainer, studioSignalBus)
    }

    // CHAT CAPABILITIES (Task 2): the chat feature's capability layer —
    // availability catalog, attachment drafts (SAF→sandbox→artifact), and
    // the governed tool/skill/MCP/search/knowledge invocation state.
    private val chatCapabilitiesViewModel: ChatCapabilitiesViewModel by viewModels {
        ChatCapabilitiesViewModelFactory(appContainer)
    }

    private val sessionsViewModel: SessionsViewModel by viewModels {
        SessionsViewModelFactory(appContainer)
    }

    // ADR-6 slice 3 (Design Closure 2026 UI-redesign track): the KNOWLEDGE
    // feature ViewModel — the RAG knowledge base, the local semantic engine
    // (previously-shared semanticModelReady), and the long-term memory
    // browser left the MainViewModel (same freeze rule).
    private val knowledgeViewModel: KnowledgeViewModel by viewModels {
        KnowledgeViewModelFactory(appContainer)
    }

    // ADR-6 slice 4 (Design Closure 2026 UI-redesign track): the GOVERNANCE
    // feature ViewModel — the observatory (capability radar + economic
    // budget) and the human approval surface left the MainViewModel (same
    // freeze rule). Collects the studio bus's network-policy changes for
    // the radar snapshot (its own display mirror).
    private val governanceViewModel: GovernanceViewModel by viewModels {
        GovernanceViewModelFactory(appContainer, studioSignalBus)
    }

    // CLOSURE §11: the SYSTEM HEALTH feature ViewModel — the user-facing
    // repair/recovery surface (interrupted executions + deterministic
    // condition repairs with honest verification results).
    private val systemHealthViewModel: com.example.presentation.viewmodel.SystemHealthViewModel by viewModels {
        com.example.presentation.di.SystemHealthViewModelFactory(appContainer)
    }

    // ADR-6 slice 5 (Design Closure 2026 UI-redesign track): the PROVIDERS
    // feature ViewModel — the provider & resource control room (control-
    // plane flows, first-run provider bootstrap seeding, connect wizard,
    // credential dialog) left the MainViewModel (same freeze rule). Its
    // init triggers the idempotent provider bootstrap seeding exactly where
    // MainViewModel's init used to.
    private val providersViewModel: ProvidersViewModel by viewModels {
        ProvidersViewModelFactory(appContainer)
    }

    // ADR-6 slice 6 (Design Closure 2026 UI-redesign track): the RADAR
    // feature ViewModel — the intelligence radar & evolution observatory
    // left the MainViewModel (same freeze rule).
    private val radarViewModel: RadarViewModel by viewModels {
        RadarViewModelFactory(appContainer)
    }

    // ADR-6 slice 6 (Design Closure 2026 UI-redesign track): the DECISION
    // feature ViewModel — the CBR-MDP cockpit left the MainViewModel (same
    // freeze rule). It COLLECTS the decision share of the studio signal bus
    // itself (the governance pattern: each feature its own stake).
    private val decisionViewModel: DecisionViewModel by viewModels {
        DecisionViewModelFactory(appContainer, studioSignalBus)
    }

    // ADR-6 slice 6 (Design Closure 2026 UI-redesign track): the WORKFLOWS
    // feature ViewModel — the plan builder, durable library and resume
    // surface left the MainViewModel (same freeze rule). The TASK BOARD
    // stays with TasksViewModel (its owner since GAP-11).
    private val workflowsViewModel: WorkflowsViewModel by viewModels {
        WorkflowsViewModelFactory(appContainer)
    }

    // ADR-6 slice 7 (Design Closure 2026 UI-redesign track): the AGENTS
    // feature ViewModel — the durable agent catalog + the runtime
    // registration seam left the MainViewModel (same freeze rule). The
    // Studio picker, the Tasks builder and the Explorer row compose on it.
    private val agentsViewModel: AgentsViewModel by viewModels {
        AgentsViewModelFactory(appContainer)
    }

    // ADR-6 slice 7 (Design Closure 2026 UI-redesign track): the
    // EXTENSIONS feature ViewModel — the MCP + skills + plugins +
    // integrations control room left the MainViewModel (same freeze rule).
    private val extensionsViewModel: ExtensionsViewModel by viewModels {
        ExtensionsViewModelFactory(appContainer)
    }

    // ADR-6 slice 7 (Design Closure 2026 UI-redesign track): the ACTIVITY
    // feature ViewModel — the unified activity feed (per-execution trace +
    // workspace-scoped audit events) left the MainViewModel (same freeze
    // rule). It COLLECTS the activity stake of the studio signal bus itself
    // (the live execution id — the governance pattern).
    private val activityViewModel: ActivityViewModel by viewModels {
        ActivityViewModelFactory(appContainer, studioSignalBus)
    }

    // UI Design Closure (phase B — D-01): the PROJECTS feature ViewModel —
    // the real project-management surface (the active-projects list, the
    // honest current-project binding mirror, create/switch/rename/archive/
    // trash through the AUTHORITATIVE services). Follows the same ADR-6
    // freeze rule as every feature VM above.
    private val projectsViewModel: ProjectsViewModel by viewModels {
        ProjectsViewModelFactory(appContainer)
    }

    // STAGE 7: the BUDGET feature ViewModel — the accounting budget
    // observatory (period balances, ledger, holds, per-provider cost) over
    // the REAL BudgetDashboardService. Follows the same ADR-6 freeze rule.
    private val budgetViewModel: com.example.presentation.viewmodel.BudgetViewModel by viewModels {
        com.example.presentation.di.BudgetViewModelFactory(appContainer)
    }

    // STAGE 7: the APP-LOCK SETTINGS feature ViewModel — the lock's real
    // control surface over the authoritative AppLockService (the backend
    // that shipped complete but had NO reachable UI until now).
    private val appLockSettingsViewModel: com.example.presentation.viewmodel.AppLockSettingsViewModel by viewModels {
        com.example.presentation.di.AppLockSettingsViewModelFactory(appContainer)
    }

    // ------------------------------------------------------------------
    // APP LOCK (backend) — thin platform integration ONLY
    // ------------------------------------------------------------------

    /** The last system-prompt availability seen (honest cover hints). */
    @Volatile
    private var appLockAvailabilityHint: String? = null

    /**
     * Forwards the app-to-background transition (single-activity app: the
     * Activity's onStop IS the app backgrounding — no new dependencies).
     */
    override fun onStop() {
        super.onStop()
        appContainer.appLockService.onAppBackgrounded()
    }

    /** Forwards the app-to-foreground transition and triggers the prompt. */
    override fun onStart() {
        super.onStart()
        appContainer.appLockService.onAppForegrounded()
        requestAppUnlock()
    }

    /**
     * Shows the SYSTEM authentication prompt when the STATE MACHINE asks for
     * it (fail-closed: availability problems keep the lock — they are honest
     * non-successes, never a bypass).
     *
     * PHASE 3 (D-16): the cover hints read from the RESOURCES
     * (applock_hint_*) — resolved in the Activity's OWN locale, so they
     * always render in the language the user selected (the same
     * D-12/D-16 extraction rule as every other user-facing literal).
     */
    private fun requestAppUnlock() {
        val service = appContainer.appLockService
        if (!service.initialized.value) return // policy not proven yet — no prompt
        if (service.currentState.value !=
            com.example.domain.core.security.applock.AppLockState.AUTHENTICATION_REQUIRED
        ) {
            return // the machine decides when a prompt is demanded
        }
        val availability = appContainer.appLockAuthenticator.checkAvailability(this)
        appLockAvailabilityHint = when (availability) {
            com.example.application.applock.AppLockAuthAvailability.READY -> null
            com.example.application.applock.AppLockAuthAvailability.NONE_ENROLLED ->
                getString(R.string.applock_hint_none_enrolled)
            com.example.application.applock.AppLockAuthAvailability.NO_HARDWARE ->
                getString(R.string.applock_hint_no_hardware)
            com.example.application.applock.AppLockAuthAvailability.HARDWARE_UNAVAILABLE ->
                getString(R.string.applock_hint_hardware_unavailable)
            com.example.application.applock.AppLockAuthAvailability.UNSUPPORTED ->
                getString(R.string.applock_hint_unsupported)
        }
        // Fail-closed: an unavailable authenticator keeps the app LOCKED (the
        // cover explains why); the state machine is not asked to authenticate.
        if (availability != com.example.application.applock.AppLockAuthAvailability.READY) return
        if (!service.beginAuthentication()) return
        appContainer.appLockAuthenticator.launchPrompt(this) { outcome ->
            service.onAuthenticationResult(outcome)
            if (outcome != com.example.domain.core.security.applock.AppLockAuthOutcome.SUCCESS) {
                // Re-arm the cover hint on the next attempt.
                appLockAvailabilityHint = null
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // FIX P2 (audit c03919d) → STAGE 7 (user round 3): FLAG_SECURE is
        // now a REAL user preference (Settings → الخصوصية) instead of a
        // hardcoded flag — SECURE BY DEFAULT: the one-time blocking read
        // applies the flag BEFORE the first frame (a protection that
        // starts as ON must never flash OFF while a flow warms up), and
        // the collector below re-applies it live whenever the policy
        // changes. The read goes through the container's SINGLE instance —
        // a second DataStore on the same file would throw (the Stage-7
        // theme lesson, applied here from the start).
        if (runBlocking { appContainer.privacySettings.loadScreenshotProtection() }) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        }
        // Audit 2026 fix: actually RUN the runtime bootstrap (previously dead
        // code) — adapter restore, MDP Q-table load, memory decay, and
        // process-death task recovery now happen on every app start.
        appContainer.bootstrapRuntime()
        // PHASE 3 (D-16 / OD-05): the language POLICY — read once per
        // Activity creation (the one-time blocking-read precedent of the
        // screenshot-protection flag; on 33+ this reads the FRAMEWORK's
        // app locales, on 24–32 the policy store attachBaseContext already
        // cached). The ONE deterministic resolution rule
        // (AppLocaleResolver.effectiveLocale) turns policy + the wrapped
        // configuration's locales into the EFFECTIVE UI locale — the
        // single source for BOTH the app-level layout direction and the
        // display-format locale (they can never disagree with the language
        // the strings render in).
        val languagePreference = appLanguageController.blockingCurrentPreference()
        val effectiveLocale = AppLocaleResolver.effectiveLocale(
            languagePreference,
            deviceLocaleLanguagesOf(this)
        )
        val appLayoutDirection = if (AppLocaleResolver.isRtl(effectiveLocale)) {
            LayoutDirection.Rtl
        } else {
            LayoutDirection.Ltr
        }
        // PHASE 5 (Contract V1.2 §8 — P5-F4/F1): the unsaved-work snapshot the
        // context-switch guards read — composed HERE from the owning feature
        // ViewModels' real state (Studio composer + canvas, chat attachment
        // drafts). The guards live in SettingsViewModel (workspace switch)
        // and ProjectsViewModel (project switch); neither reads another
        // feature's state itself.
        val unsavedWorkSnapshot: () -> com.example.presentation.state.UnsavedWork = {
            com.example.presentation.state.UnsavedWork.detect(
                promptInput = studioViewModel.state.value.promptInput,
                attachmentDraftCount = chatCapabilitiesViewModel.state.value.attachmentDrafts.size,
                importingAttachment = chatCapabilitiesViewModel.state.value.isImportingAttachment,
                artifactCanvasEdits = studioViewModel.state.value.hasUnsavedArtifactEdits
            )
        }
        settingsViewModel.attachUnsavedWorkProvider(unsavedWorkSnapshot)
        projectsViewModel.attachUnsavedWorkProvider(unsavedWorkSnapshot)
        setContent {
            // STAGE 7 — the REAL theme setting: the persisted policy resolves
            // against the live system dark-mode at composition time (SYSTEM
            // follows instantly; LIGHT/DARK pin the scheme). The Settings
            // screen writes the policy; the shell resolves it — the same
            // value+lambda ownership split as every other feature seam.
            val themeMode by appContainer.themeSettings.mode.collectAsState(
                initial = com.example.domain.core.ui.ThemeMode.SYSTEM
            )
            // STAGE 7 (user round 3): the screenshot-protection POLICY —
            // collected live so the flag re-applies the moment the user
            // flips the Settings toggle (no restart, no re-lock).
            val screenshotProtection by appContainer.privacySettings.screenshotProtection.collectAsState(
                initial = com.example.infrastructure.preferences.PrivacySettingsDataStore.DEFAULT_SCREENSHOT_PROTECTION
            )
            // STEP 2 (navigation modes, D-14): the navigation POLICY —
            // collected live from the process-owned store so a mode switch
            // in Settings re-shells the SAME composition immediately (the
            // NavHost and its back stack are untouched — only the chrome
            // around them changes). The value+lambda ownership split is
            // exactly the theme policy's.
            val navPolicy by navigationSettings.settings.collectAsState(
                initial = com.example.domain.core.ui.NavigationSettings.DEFAULT
            )
            LaunchedEffect(screenshotProtection) {
                if (screenshotProtection) {
                    window.setFlags(
                        WindowManager.LayoutParams.FLAG_SECURE,
                        WindowManager.LayoutParams.FLAG_SECURE
                    )
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val darkTheme = when (themeMode) {
                com.example.domain.core.ui.ThemeMode.SYSTEM -> systemDark
                com.example.domain.core.ui.ThemeMode.LIGHT -> false
                com.example.domain.core.ui.ThemeMode.DARK -> true
            }
            MyApplicationTheme(
                darkTheme = darkTheme,
                // PHASE 3 (3.1 / D-16): the typography foundation is BOUND
                // to the SAME effective locale that drives the layout
                // direction and LocalAppDisplayLocale (the unified
                // workspaceTypography builder — FontFamily.Default stays;
                // the shipped measurements are unchanged, both supported
                // locales resolve to the same scale today).
                typography = workspaceTypography(effectiveLocale)
            ) {
                // PHASE 3 (D-16 / OD-05): the app-level layout direction is
                // DERIVED from the effective UI locale (AppLocaleResolver:
                // Arabic RTL / English LTR / the Arabic-default fallback
                // stays RTL so the mirrored layout never mismatches the
                // rendered script) — replacing the transitional hard-coded
                // RTL pin D-1 documented (BILINGUAL-READINESS-AUDIT
                // §4.1/§4.2: flip the value's SOURCE, not the layouts).
                // The SAME resolution provides the display-format locale
                // (AppDisplayFormat's LocalAppDisplayLocale) so numbers/
                // dates/currency always agree with the rendered strings.
                CompositionLocalProvider(
                    LocalLayoutDirection provides appLayoutDirection,
                    LocalAppDisplayLocale provides effectiveLocale
                ) {
                    // APP LOCK GATE: while the state machine demands
                    // authentication the app content is NOT composed at all
                    // (fail-closed cover; the system prompt is launched through
                    // the thin adapter above — no security logic here).
                    AppLockGate(
                        lockStateFlow = appContainer.appLockService.currentState,
                        initializedFlow = appContainer.appLockService.initialized,
                        availabilityText = { appLockAvailabilityHint },
                        onUnlockRequested = { requestAppUnlock() }
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.background
                        ) {
                            MainAppScreen(
                                viewModel = viewModel,
                                tasksViewModel = tasksViewModel,
                                filesViewModel = filesViewModel,
                                settingsViewModel = settingsViewModel,
                                studioViewModel = studioViewModel,
                                chatCapabilitiesViewModel = chatCapabilitiesViewModel,
                                sessionsViewModel = sessionsViewModel,
                                knowledgeViewModel = knowledgeViewModel,
                                governanceViewModel = governanceViewModel,
                                providersViewModel = providersViewModel,
                                radarViewModel = radarViewModel,
                                decisionViewModel = decisionViewModel,
                                workflowsViewModel = workflowsViewModel,
                                agentsViewModel = agentsViewModel,
                                extensionsViewModel = extensionsViewModel,
                                activityViewModel = activityViewModel,
                                projectsViewModel = projectsViewModel,
                                systemHealthViewModel = systemHealthViewModel,
                                // STAGE 7: the budget observatory + the app-lock
                                // settings surface + the theme policy.
                                budgetViewModel = budgetViewModel,
                                appLockSettingsViewModel = appLockSettingsViewModel,
                                themeMode = themeMode,
                                onThemeMode = { mode ->
                                    lifecycleScope.launch {
                                        appContainer.themeSettings.saveMode(mode)
                                    }
                                },
                                screenshotProtection = screenshotProtection,
                                onScreenshotProtection = { enabled ->
                                    lifecycleScope.launch {
                                        appContainer.privacySettings.saveScreenshotProtection(enabled)
                                    }
                                },
                                // STEP 2: the navigation policy (value +
                                // lambda — the store stays the shell's).
                                navigationSettings = navPolicy,
                                onNavigationSettingsChange = { updated ->
                                    lifecycleScope.launch {
                                        navigationSettings.savePolicy(updated)
                                    }
                                },
                                // PHASE 3 (D-16/OD-05): the language policy
                                // (value + lambda — the exact value+lambda
                                // ownership split of themeMode: the Activity
                                // owns the store AND the controller; the
                                // Settings language category reads and writes
                                // the policy only). On 33+ the framework
                                // persists the choice and recreates the
                                // Activity itself; on 24–32 the controller
                                // persists to the policy store and THIS
                                // caller recreates (the returned flag) — the
                                // documented compat mechanism, chosen BY the
                                // controller, invisible to this call site.
                                // Both paths preserve the session/project/
                                // workspace/path (recreation by design).
                                appLanguagePreference = languagePreference,
                                onAppLanguagePreference = { preference ->
                                    lifecycleScope.launch {
                                        if (appLanguageController.applyPreference(preference)) {
                                            recreate()
                                        }
                                    }
                                },
                                // D-FIW-8 (continuation round 2): the unified
                                // execution center's per-taskId VM factory —
                                // the route composes it inside NavHost with
                                // the taskId path argument.
                                executionDetailViewModelFactory = { taskId ->
                                    com.example.presentation.di.ExecutionDetailViewModelFactory(appContainer, taskId)
                                },
                                // PHASE 5 (P5-F3): the project Artifact Browser's
                                // per-(workspaceId, projectId) VM factory.
                                artifactsViewModelFactory = { workspaceId, projectId ->
                                    com.example.presentation.di.ArtifactsViewModelFactory(appContainer, workspaceId, projectId)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
