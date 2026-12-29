package com.example.presentation.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.core.network.NetworkPolicy
import com.example.domain.core.security.applock.AppLockMode
import com.example.domain.core.security.applock.AppLockTimeout
import com.example.domain.core.task.AutonomyPolicy
import com.example.domain.core.ui.AppLanguagePreference
import com.example.domain.core.ui.ThemeMode
import com.example.infrastructure.persistence.AppDatabase
import com.example.presentation.ui.components.InfoRow
import com.example.presentation.ui.components.StatusBadge
import com.example.presentation.ui.navigation.WorkspaceRoutes
import com.example.presentation.viewmodel.AppLockSettingsViewModel
import com.example.presentation.viewmodel.MainViewModel
import com.example.presentation.viewmodel.SettingsViewModel

/**
 * ============================================================================
 * SettingsScreen — STAGE 7: the CONVENTIONAL settings redesign
 * ============================================================================
 *
 * The 12-category hub (UI Design Closure phase C — defect D-07) is redrawn
 * as the settings surface users know: every category row carries an icon
 * tile, a title, and a one-line SUMMARY of what the section governs; rows
 * that ARE a single preference carry their control ON the row (the app-lock
 * master switch); expanding a section reveals its real controls.
 *
 * STAGE 7 converts two former "honest note" categories into REAL ones:
 *  - PRIVACY & SECURITY — the app-lock settings (enable switch, mode,
 *    timeout, the device's honest authenticator availability) through the
 *    authoritative [AppLockSettingsViewModel];
 *  - APPEARANCE — the real theme mode (system / light / dark) persisted
 *    through the theme settings port and resolved by the shell;
 *  - BUDGET — deep links BOTH to the new accounting budget surface (the
 *    Stage-7 BudgetScreen) and the governance observatory.
 *
 * The honesty rule is unchanged: categories with NO real capability (account,
 * data) still render honest notes — never fabricated toggles. PHASE 3
 * (D-16/OD-05) converted the LANGUAGE category from its superseded honest
 * note («العربية فقط») to the REAL three-option picker (system default /
 * العربية / English) over the per-API language mechanism.
 * All category testTags are pinned (SettingsCategoriesTest).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    settingsViewModel: SettingsViewModel,
    onNavigate: (String) -> Unit,
    /** ADR-6 slice 2: the SESSION policy value (owned by StudioViewModel). */
    sessionNetworkPolicy: NetworkPolicy,
    /** ADR-6 slice 2: delegates the mutation to the studio feature VM. */
    onSessionNetworkPolicy: (NetworkPolicy) -> Unit,
    /**
     * ADR-6 slice 3: the SEMANTIC ENGINE readiness (owned by
     * KnowledgeViewModel) — passed as value + lambda, same delegation as
     * the session policy above.
     */
    semanticModelReady: Boolean,
    /** ADR-6 slice 3: honest in-flight flag for the provisioning button. */
    isProvisioningSemanticModel: Boolean,
    /** ADR-6 slice 3: delegates the mutation to the knowledge feature VM. */
    onProvisionSemanticModel: () -> Unit,
    /** STAGE 7: the app-lock settings feature VM (the lock's REAL controls). */
    appLockViewModel: AppLockSettingsViewModel? = null,
    /** STAGE 7: the persisted theme mode (value + lambda — the shell owns it). */
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeMode: (ThemeMode) -> Unit = {},
    /**
     * STAGE 7 (user round 3): the screenshot-protection policy (FLAG_SECURE)
     * — value + lambda; the shell owns the store AND the window flag, this
     * surface reads and writes the policy only.
     */
    screenshotProtection: Boolean = true,
    onScreenshotProtection: (Boolean) -> Unit = {},
    /**
     * STEP 2 (navigation modes, D-14): the persisted navigation POLICY —
     * value + lambda, the theme pattern. This surface renders ONLY the
     * three frozen modes and the per-mode toggles D-14 §0.2 lists, and
     * shows each mode's own options only while that mode is selected
     * («لا تُعرض خيارات لا تنطبق عليه»). The shell owns the store.
     */
    navigationSettings: com.example.domain.core.ui.NavigationSettings = com.example.domain.core.ui.NavigationSettings.DEFAULT,
    onNavigationSettingsChange: (com.example.domain.core.ui.NavigationSettings) -> Unit = {},
    /**
     * PHASE 3 (D-16 / OD-05): the app language POLICY (value + lambda —
     * the theme/navigation pattern; the Activity owns the process-owned
     * store AND the per-API application controller, this surface reads
     * and writes the policy only).
     */
    appLanguagePreference: AppLanguagePreference = AppLanguagePreference.SYSTEM,
    onAppLanguagePreference: (AppLanguagePreference) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val allWorkspaces by settingsViewModel.allWorkspaces.collectAsState()
    val activeWorkspace by settingsViewModel.activeWorkspace.collectAsState()
    val settingsState by settingsViewModel.state.collectAsState()
    val appLockState = appLockViewModel?.state?.collectAsState()?.value
    var createWorkspaceOpen by rememberSaveable { mutableStateOf(false) }
    // One expanded category at a time (accordion).
    var expandedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(settingsState.errorMessage) {
        settingsState.errorMessage?.let { error ->
            snackbarHostState.showSnackbar(error)
            settingsViewModel.dismissError()
        }
    }
    // PHASE 5 (P5-F4 §4.4.C): a completed rename is confirmed once, honestly
    // (the resource-keyed message resolves with the new name at display).
    val renameDoneMessage: String? = settingsState.renameSuccess?.let { name ->
        stringResource(R.string.ws_rename_done, name)
    }
    LaunchedEffect(renameDoneMessage) {
        if (renameDoneMessage != null) {
            snackbarHostState.showSnackbar(renameDoneMessage)
            settingsViewModel.dismissRenameSuccess()
        }
    }
    LaunchedEffect(appLockState?.errorMessage) {
        appLockState?.errorMessage?.let { error ->
            snackbarHostState.showSnackbar(error)
            appLockViewModel?.dismissError()
        }
    }

    Scaffold(
        modifier = modifier.testTag("screen_settings"),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("settings_categories_list"),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // ===================== 1. Account (honest) =====================
            item {
                SettingsCategory(
                    icon = Icons.Default.AccountCircle,
                    title = stringResource(R.string.settings_cat_account),
                    summary = stringResource(R.string.set_account_summary),
                    tag = "settings_cat_account",
                    expanded = expandedCategory == "account",
                    onToggle = { expandedCategory = if (expandedCategory == "account") null else "account" }
                ) {
                    HonestNote(text = stringResource(R.string.settings_cat_account_honest))
                }
            }

            // ===================== 2. Privacy & security (REAL: app lock) =====================
            item {
                val lockPolicy = appLockState?.policy
                SettingsCategory(
                    icon = Icons.Default.Security,
                    title = stringResource(R.string.settings_cat_privacy),
                    summary = if (lockPolicy?.enabled == true) {
                        stringResource(
                            R.string.set_lock_enabled_prefix,
                            if (lockPolicy.mode == AppLockMode.IMMEDIATE) {
                                stringResource(R.string.set_lock_mode_immediate_short)
                            } else stringResource(R.string.set_lock_mode_timeout_short)
                        ) + stringResource(R.string.settings_cat_privacy_lock_summary)
                    } else {
                        stringResource(R.string.settings_cat_privacy_lock_summary)
                    },
                    tag = "settings_cat_privacy",
                    expanded = expandedCategory == "privacy",
                    onToggle = { expandedCategory = if (expandedCategory == "privacy") null else "privacy" }
                    // STAGE 7 (user round 4 — the privacy scoping): the lock
                    // switch NO LONGER lives on the category header. On the
                    // tab row it read as a master switch governing the WHOLE
                    // privacy tab (the user's report: «المفتاح لتشغيل القفل
                    // يطبق على تبويب الخصوصية كاملاً») — while it actually
                    // controls only the app lock. It is now a labeled row
                    // INSIDE the lock section, scoped exactly like every
                    // other setting (the mode radios, the timeouts, the
                    // screenshot-protection row — each its own control, none
                    // implying it governs the tab).
                ) {
                    if (appLockViewModel == null || appLockState == null) {
                        HonestNote(text = stringResource(R.string.settings_cat_privacy_body))
                    } else {
                        // The device's honest authentication capability.
                        when {
                            !appLockState.initialized -> Text(
                                stringResource(R.string.set_lock_loading),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            appLockState.availabilityReady -> Text(
                                stringResource(R.string.settings_cat_privacy_lock_ready),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            appLockState.availability != null -> Text(
                                stringResource(R.string.settings_cat_privacy_lock_not_ready),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.settings_cat_privacy_lock_title),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        // STAGE 7 (user round 4): the lock's OWN switch — one
                        // labeled row, scoped to the lock section only (never
                        // on the category header where it read as governing
                        // the whole privacy tab).
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("row_app_lock_enabled")
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.set_lock_enable_title),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    text = stringResource(R.string.set_lock_enable_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = lockPolicy?.enabled == true,
                                onCheckedChange = { appLockViewModel.setEnabled(it) },
                                modifier = Modifier.testTag("switch_app_lock_enabled")
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        // Mode selection (only meaningful while enabled).
                        SettingsRadioRow(
                            label = stringResource(R.string.settings_cat_privacy_lock_mode_immediate),
                            hint = stringResource(R.string.set_lock_immediate_hint),
                            selected = lockPolicy?.mode == AppLockMode.IMMEDIATE,
                            enabled = lockPolicy?.enabled == true,
                            tag = "radio_lock_immediate"
                        ) { appLockViewModel.setMode(AppLockMode.IMMEDIATE) }
                        SettingsRadioRow(
                            label = stringResource(R.string.settings_cat_privacy_lock_mode_timeout),
                            hint = stringResource(R.string.set_lock_timeout_hint),
                            selected = lockPolicy?.mode == AppLockMode.AFTER_TIMEOUT,
                            enabled = lockPolicy?.enabled == true,
                            tag = "radio_lock_timeout"
                        ) { appLockViewModel.setMode(AppLockMode.AFTER_TIMEOUT) }
                        // Timeout catalogue (only for AFTER_TIMEOUT).
                        if (lockPolicy?.mode == AppLockMode.AFTER_TIMEOUT && lockPolicy.enabled) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.settings_cat_privacy_lock_timeout_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(
                                    AppLockTimeout.S30 to stringResource(R.string.settings_cat_privacy_lock_timeout_s30),
                                    AppLockTimeout.M1 to stringResource(R.string.settings_cat_privacy_lock_timeout_m1),
                                    AppLockTimeout.M5 to stringResource(R.string.settings_cat_privacy_lock_timeout_m5),
                                    AppLockTimeout.M15 to stringResource(R.string.settings_cat_privacy_lock_timeout_m15)
                                ).forEach { (timeout, label) ->
                                    FilterChip(
                                        selected = lockPolicy.timeout == timeout,
                                        onClick = { appLockViewModel.setTimeout(timeout) },
                                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("chip_lock_timeout_${timeout.name}")
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.settings_cat_privacy_lock_instant_note),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalRule()
                        Spacer(modifier = Modifier.height(8.dp))
                        // STAGE 7 (user round 3): the SCREENSHOT-PROTECTION
                        // toggle — a REAL preference now (FLAG_SECURE),
                        // secure by default, applied live by the shell the
                        // moment it flips (no restart).
                        Text(
                            text = stringResource(R.string.settings_cat_privacy_screenshot_title),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("row_screenshot_protection")
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_cat_privacy_screenshot_label),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    text = stringResource(R.string.settings_cat_privacy_screenshot_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = screenshotProtection,
                                onCheckedChange = onScreenshotProtection,
                                modifier = Modifier.testTag("switch_screenshot_protection")
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalRule()
                        Spacer(modifier = Modifier.height(8.dp))
                        HonestNote(text = stringResource(R.string.settings_cat_privacy_body))
                    }
                }
            }

            // ===================== 3. Appearance (REAL: theme mode) =====================
            item {
                val themeSummary = when (themeMode) {
                    ThemeMode.SYSTEM -> stringResource(R.string.settings_cat_appearance_theme_system)
                    ThemeMode.LIGHT -> stringResource(R.string.settings_cat_appearance_theme_light)
                    ThemeMode.DARK -> stringResource(R.string.settings_cat_appearance_theme_dark)
                }
                SettingsCategory(
                    icon = Icons.Default.Palette,
                    title = stringResource(R.string.settings_cat_appearance),
                    summary = stringResource(R.string.set_theme_mode_summary, themeSummary),
                    tag = "settings_cat_appearance",
                    expanded = expandedCategory == "appearance",
                    onToggle = { expandedCategory = if (expandedCategory == "appearance") null else "appearance" }
                ) {
                    Text(
                        text = stringResource(R.string.settings_cat_appearance_theme_title),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    SettingsRadioRow(
                        label = stringResource(R.string.settings_cat_appearance_theme_system),
                        hint = stringResource(R.string.set_theme_system_hint),
                        selected = themeMode == ThemeMode.SYSTEM,
                        tag = "radio_theme_system",
                        onClick = { onThemeMode(ThemeMode.SYSTEM) }
                    )
                    SettingsRadioRow(
                        label = stringResource(R.string.settings_cat_appearance_theme_light),
                        hint = stringResource(R.string.set_theme_light_hint),
                        selected = themeMode == ThemeMode.LIGHT,
                        tag = "radio_theme_light",
                        onClick = { onThemeMode(ThemeMode.LIGHT) }
                    )
                    SettingsRadioRow(
                        label = stringResource(R.string.settings_cat_appearance_theme_dark),
                        hint = stringResource(R.string.set_theme_dark_hint),
                        selected = themeMode == ThemeMode.DARK,
                        tag = "radio_theme_dark",
                        onClick = { onThemeMode(ThemeMode.DARK) }
                    )
                }
            }

            // ============ 3b. Navigation (REAL: the three frozen modes, D-14) ============
            item {
                val modeSummary = when (navigationSettings.mode) {
                    com.example.domain.core.ui.NavigationMode.BOTTOM ->
                        stringResource(R.string.nav_mode_bottom)
                    com.example.domain.core.ui.NavigationMode.SIDE ->
                        stringResource(R.string.nav_mode_side)
                    com.example.domain.core.ui.NavigationMode.ADAPTIVE ->
                        stringResource(R.string.nav_mode_adaptive)
                }
                SettingsCategory(
                    icon = Icons.Default.Navigation,
                    title = stringResource(R.string.settings_cat_navigation),
                    summary = stringResource(R.string.set_nav_mode_summary, modeSummary),
                    tag = "settings_cat_navigation",
                    expanded = expandedCategory == "navigation",
                    onToggle = { expandedCategory = if (expandedCategory == "navigation") null else "navigation" }
                ) {
                    Text(
                        text = stringResource(R.string.navigation_mode_title),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    // EXACTLY the three frozen modes (D-14) — no fourth
                    // option, no re-opening of the frozen decision.
                    SettingsRadioRow(
                        label = stringResource(R.string.nav_mode_bottom),
                        hint = stringResource(R.string.nav_mode_bottom_desc),
                        selected = navigationSettings.mode == com.example.domain.core.ui.NavigationMode.BOTTOM,
                        tag = "radio_nav_mode_bottom",
                        onClick = {
                            onNavigationSettingsChange(
                                navigationSettings.copy(mode = com.example.domain.core.ui.NavigationMode.BOTTOM)
                            )
                        }
                    )
                    SettingsRadioRow(
                        label = stringResource(R.string.nav_mode_side),
                        hint = stringResource(R.string.nav_mode_side_desc),
                        selected = navigationSettings.mode == com.example.domain.core.ui.NavigationMode.SIDE,
                        tag = "radio_nav_mode_side",
                        onClick = {
                            onNavigationSettingsChange(
                                navigationSettings.copy(mode = com.example.domain.core.ui.NavigationMode.SIDE)
                            )
                        }
                    )
                    SettingsRadioRow(
                        label = stringResource(R.string.nav_mode_adaptive),
                        hint = stringResource(R.string.nav_mode_adaptive_desc),
                        selected = navigationSettings.mode == com.example.domain.core.ui.NavigationMode.ADAPTIVE,
                        tag = "radio_nav_mode_adaptive",
                        onClick = {
                            onNavigationSettingsChange(
                                navigationSettings.copy(mode = com.example.domain.core.ui.NavigationMode.ADAPTIVE)
                            )
                        }
                    )

                    // ------- The selected mode's OWN options only -------
                    // D-14 §0.2: per-mode settings appear only when that
                    // mode is selected; inapplicable options are never
                    // shown. A mode switch keeps the stored toggles —
                    // «تُحفظ التفضيلات بصورة دائمة» — they simply
                    // re-apply when the mode supports them again.
                    when (navigationSettings.mode) {
                        com.example.domain.core.ui.NavigationMode.BOTTOM -> {
                            Spacer(modifier = Modifier.height(6.dp))
                            SettingsSwitchRow(
                                label = stringResource(R.string.navigation_lock_taskbar),
                                hint = stringResource(R.string.navigation_lock_taskbar_summary),
                                checked = navigationSettings.lockTaskbar,
                                tag = "switch_lock_taskbar",
                                onCheckedChange = { enabled ->
                                    onNavigationSettingsChange(
                                        navigationSettings.copy(lockTaskbar = enabled)
                                    )
                                }
                            )
                        }

                        com.example.domain.core.ui.NavigationMode.SIDE -> {
                            Spacer(modifier = Modifier.height(6.dp))
                            SettingsSwitchRow(
                                label = stringResource(R.string.navigation_primary_collapse),
                                hint = stringResource(R.string.navigation_primary_collapse_summary),
                                checked = navigationSettings.primarySidebarCollapsed,
                                tag = "switch_primary_collapsed",
                                onCheckedChange = { collapsed ->
                                    onNavigationSettingsChange(
                                        navigationSettings.copy(primarySidebarCollapsed = collapsed)
                                    )
                                }
                            )
                            SettingsSwitchRow(
                                label = stringResource(R.string.navigation_secondary_enable),
                                hint = stringResource(R.string.navigation_secondary_enable_summary),
                                checked = navigationSettings.secondaryPanelEnabled,
                                tag = "switch_secondary_enabled",
                                onCheckedChange = { enabled ->
                                    onNavigationSettingsChange(
                                        navigationSettings.copy(secondaryPanelEnabled = enabled)
                                    )
                                }
                            )
                            if (navigationSettings.secondaryPanelEnabled) {
                                SettingsSwitchRow(
                                    label = stringResource(R.string.navigation_secondary_collapse),
                                    hint = stringResource(R.string.navigation_secondary_collapse_summary),
                                    checked = navigationSettings.secondaryPanelCollapsed,
                                    tag = "switch_secondary_collapse",
                                    onCheckedChange = { collapsed ->
                                        onNavigationSettingsChange(
                                            navigationSettings.copy(secondaryPanelCollapsed = collapsed)
                                        )
                                    }
                                )
                            }
                        }

                        com.example.domain.core.ui.NavigationMode.ADAPTIVE -> {
                            Spacer(modifier = Modifier.height(6.dp))
                            SettingsSwitchRow(
                                label = stringResource(R.string.navigation_secondary_enable),
                                hint = stringResource(R.string.navigation_secondary_enable_summary),
                                checked = navigationSettings.secondaryPanelEnabled,
                                tag = "switch_secondary_enabled",
                                onCheckedChange = { enabled ->
                                    onNavigationSettingsChange(
                                        navigationSettings.copy(secondaryPanelEnabled = enabled)
                                    )
                                }
                            )
                            if (navigationSettings.secondaryPanelEnabled) {
                                SettingsSwitchRow(
                                    label = stringResource(R.string.navigation_secondary_collapse),
                                    hint = stringResource(R.string.navigation_secondary_collapse_summary),
                                    checked = navigationSettings.secondaryPanelCollapsed,
                                    tag = "switch_secondary_collapse",
                                    onCheckedChange = { collapsed ->
                                        onNavigationSettingsChange(
                                            navigationSettings.copy(secondaryPanelCollapsed = collapsed)
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // ===================== 4. Language (REAL: the Phase-3 picker, D-16/OD-05) =====================
            item {
                // The current selection's own label (العربية / English
                // render as their own names in BOTH locales — the endonym
                // rule; System renders its own localized label).
                val currentLanguageLabel = when (appLanguagePreference) {
                    AppLanguagePreference.SYSTEM -> stringResource(R.string.settings_language_system)
                    AppLanguagePreference.ARABIC -> stringResource(R.string.settings_language_arabic)
                    AppLanguagePreference.ENGLISH -> stringResource(R.string.settings_language_english)
                }
                SettingsCategory(
                    icon = Icons.Default.Language,
                    title = stringResource(R.string.settings_cat_language),
                    summary = stringResource(R.string.settings_language_current, currentLanguageLabel),
                    tag = "settings_cat_language",
                    expanded = expandedCategory == "language",
                    onToggle = { expandedCategory = if (expandedCategory == "language") null else "language" }
                ) {
                    // PHASE 3 (D-16 / OD-05): the REAL three-option picker
                    // over the per-API language mechanism. This category's
                    // former honest note («العربية فقط • RTL مثبّت») was
                    // superseded by the shipped bilingual capability — the
                    // strings live in strings_phase3 in BOTH locales with
                    // full parity; the write flows through the value+lambda
                    // policy seam (the Activity applies it through the
                    // controller: framework per-app locales on 33+, the
                    // documented compat path on 24–32 — both preserve the
                    // choice and keep the session/project/workspace/path).
                    Text(
                        text = stringResource(R.string.settings_language_title),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    SettingsRadioRow(
                        label = stringResource(R.string.settings_language_system),
                        hint = stringResource(R.string.settings_language_system_desc),
                        selected = appLanguagePreference == AppLanguagePreference.SYSTEM,
                        tag = "radio_language_system",
                        onClick = { onAppLanguagePreference(AppLanguagePreference.SYSTEM) }
                    )
                    SettingsRadioRow(
                        label = stringResource(R.string.settings_language_arabic),
                        hint = stringResource(R.string.settings_language_arabic_desc),
                        selected = appLanguagePreference == AppLanguagePreference.ARABIC,
                        tag = "radio_language_arabic",
                        onClick = { onAppLanguagePreference(AppLanguagePreference.ARABIC) }
                    )
                    SettingsRadioRow(
                        label = stringResource(R.string.settings_language_english),
                        hint = stringResource(R.string.settings_language_english_desc),
                        selected = appLanguagePreference == AppLanguagePreference.ENGLISH,
                        tag = "radio_language_english",
                        onClick = { onAppLanguagePreference(AppLanguagePreference.ENGLISH) }
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.settings_language_switch_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // ===================== 5. Chat & AI (real controls) =====================
            item {
                SettingsCategory(
                    icon = Icons.Default.Psychology,
                    title = stringResource(R.string.settings_cat_chat_ai),
                    summary = stringResource(R.string.set_chat_ai_summary),
                    tag = "settings_cat_chat_ai",
                    expanded = expandedCategory == "chat_ai",
                    onToggle = { expandedCategory = if (expandedCategory == "chat_ai") null else "chat_ai" }
                ) {
                    PolicyGroupHeader(
                        icon = Icons.Default.Language,
                        title = stringResource(R.string.set_policy_network_title)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    NetworkPolicy.entries.forEach { policy ->
                        PolicyOptionRow(
                            label = policy.displayName,
                            hint = when {
                                !policy.allowsCloud -> stringResource(R.string.set_policy_offline_hint)
                                policy == NetworkPolicy.CLOUD_FIRST ->
                                    stringResource(R.string.set_policy_cloud_hint)
                                else -> stringResource(R.string.set_policy_local_hint)
                            },
                            selected = sessionNetworkPolicy == policy,
                            onClick = { onSessionNetworkPolicy(policy) }
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    PolicyGroupHeader(
                        icon = Icons.Default.Security,
                        title = stringResource(R.string.set_policy_autonomy_title)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    AutonomyPolicy.entries.forEach { policy ->
                        PolicyOptionRow(
                            label = policy.displayName.substringBefore(" ("),
                            hint = policy.displayName.substringAfter("(").substringBefore(")"),
                            selected = state.autonomyPolicy == policy,
                            onClick = { settingsViewModel.setAutonomyPolicy(policy) }
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    PolicyGroupHeader(
                        icon = Icons.Default.Psychology,
                        title = stringResource(R.string.set_policy_semantic_title)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.set_semantic_status_label),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (semanticModelReady) {
                            StatusBadge(
                                stringResource(R.string.set_semantic_ready),
                                MaterialTheme.colorScheme.tertiary
                            )
                        } else {
                            StatusBadge(
                                stringResource(R.string.set_semantic_not_ready),
                                MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = onProvisionSemanticModel,
                        enabled = !isProvisioningSemanticModel && !semanticModelReady,
                        modifier = Modifier.fillMaxWidth().testTag("btn_settings_provision_semantic")
                    ) {
                        if (isProvisioningSemanticModel) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.set_semantic_provisioning))
                        } else {
                            Text(
                                if (semanticModelReady) stringResource(R.string.set_semantic_ready_action)
                                else stringResource(R.string.set_semantic_provision_action)
                            )
                        }
                    }
                }
            }

            // ===================== 6. Workspace (real controls) =====================
            item {
                SettingsCategory(
                    icon = Icons.Default.Workspaces,
                    title = stringResource(R.string.settings_cat_workspace),
                    summary = stringResource(
                        R.string.set_workspace_summary,
                        allWorkspaces.size,
                        activeWorkspace?.name ?: "—"
                    ),
                    tag = "settings_cat_workspace",
                    expanded = expandedCategory == "workspace",
                    onToggle = { expandedCategory = if (expandedCategory == "workspace") null else "workspace" },
                    trailing = {
                        // No weight here: a RowScope.weight(0f) is ILLEGAL in
                        // Compose (weight must be > 0) — the natural-width
                        // button plus the 1-line ellipsized label keeps the
                        // weighted title Column safe from starvation.
                        TextButton(
                            onClick = { createWorkspaceOpen = true }
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                stringResource(R.string.set_workspace_new),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        allWorkspaces.forEach { workspace ->
                            val isActive = workspace.id == activeWorkspace?.id
                            WorkspaceCard(
                                workspaceName = workspace.name,
                                workspaceDescription = workspace.description,
                                networkPolicyLabel = workspace.networkPolicy.displayName.substringBefore(" ("),
                                projectLabel = if (workspace.activeProjectId > 0) {
                                    stringResource(
                                        R.string.set_workspace_project_id,
                                        workspace.activeProjectId
                                    )
                                } else stringResource(R.string.set_workspace_no_project),
                                isActive = isActive,
                                isSwitching = isActive.not() && settingsState.isSwitchingWorkspace,
                                onClick = { settingsViewModel.switchWorkspace(workspace.id) },
                                onRename = { settingsViewModel.startRename(workspace.id) }
                            )
                        }
                    }
                }
            }

            // ===================== 7. Network (real controls) =====================
            item {
                SettingsCategory(
                    icon = Icons.Default.Language,
                    title = stringResource(R.string.settings_cat_network),
                    summary = stringResource(R.string.set_network_summary),
                    tag = "settings_cat_network",
                    expanded = expandedCategory == "network",
                    onToggle = { expandedCategory = if (expandedCategory == "network") null else "network" }
                ) {
                    Text(
                        text = stringResource(R.string.set_network_policy_title),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    NetworkPolicy.entries.forEach { policy ->
                        PolicyOptionRow(
                            label = policy.displayName,
                            hint = stringResource(R.string.set_network_policy_hint),
                            selected = activeWorkspace?.networkPolicy == policy,
                            onClick = { settingsViewModel.updateWorkspaceNetworkPolicy(policy) }
                        )
                    }
                }
            }

            // ===================== 8. Budget & usage =====================
            item {
                SettingsCategory(
                    icon = Icons.Default.AttachMoney,
                    title = stringResource(R.string.settings_cat_budget),
                    summary = stringResource(R.string.set_budget_summary),
                    tag = "settings_cat_budget",
                    expanded = expandedCategory == "budget",
                    onToggle = { expandedCategory = if (expandedCategory == "budget") null else "budget" }
                ) {
                    HonestNote(text = stringResource(R.string.settings_cat_budget_body))
                    DeepLinkRow(
                        label = stringResource(R.string.settings_cat_budget_open_ledger),
                        tag = "btn_settings_open_budget"
                    ) { onNavigate(WorkspaceRoutes.BUDGET) }
                    DeepLinkRow(
                        label = stringResource(R.string.settings_cat_budget_open),
                        tag = "btn_settings_open_governance"
                    ) { onNavigate(WorkspaceRoutes.GOVERNANCE) }
                }
            }

            // ===================== 9. Providers =====================
            item {
                SettingsCategory(
                    icon = Icons.Default.Dns,
                    title = stringResource(R.string.settings_cat_providers),
                    summary = stringResource(R.string.set_providers_summary),
                    tag = "settings_cat_providers",
                    expanded = expandedCategory == "providers",
                    onToggle = { expandedCategory = if (expandedCategory == "providers") null else "providers" }
                ) {
                    HonestNote(text = stringResource(R.string.settings_cat_providers_body))
                    DeepLinkRow(
                        label = stringResource(R.string.settings_cat_providers_open),
                        tag = "btn_settings_open_providers"
                    ) { onNavigate(WorkspaceRoutes.PROVIDERS) }
                }
            }

            // ===================== 10. Tools & extensions =====================
            item {
                SettingsCategory(
                    icon = Icons.Default.Construction,
                    title = stringResource(R.string.settings_cat_tools),
                    summary = stringResource(R.string.set_tools_summary),
                    tag = "settings_cat_tools",
                    expanded = expandedCategory == "tools",
                    onToggle = { expandedCategory = if (expandedCategory == "tools") null else "tools" }
                ) {
                    HonestNote(text = stringResource(R.string.settings_cat_tools_body))
                    DeepLinkRow(
                        label = stringResource(R.string.settings_cat_tools_open),
                        tag = "btn_settings_open_extensions"
                    ) { onNavigate(WorkspaceRoutes.EXTENSIONS) }
                }
            }

            // ===================== 11. Data (honest) =====================
            item {
                SettingsCategory(
                    icon = Icons.Default.Download,
                    title = stringResource(R.string.settings_cat_data),
                    summary = stringResource(R.string.set_data_summary),
                    tag = "settings_cat_data",
                    expanded = expandedCategory == "data",
                    onToggle = { expandedCategory = if (expandedCategory == "data") null else "data" }
                ) {
                    HonestNote(text = stringResource(R.string.settings_cat_data_honest))
                }
            }

            // ===================== 12. About (real, honest) =====================
            item {
                SettingsCategory(
                    icon = Icons.Default.Info,
                    title = stringResource(R.string.settings_cat_about),
                    summary = "AI-V0 Ultimate • Room v${AppDatabase.SCHEMA_VERSION}",
                    tag = "settings_cat_about",
                    expanded = expandedCategory == "about",
                    onToggle = { expandedCategory = if (expandedCategory == "about") null else "about" }
                ) {
                    InfoRow(
                        label = stringResource(R.string.set_about_app_label),
                        value = "AI-V0 Ultimate"
                    )
                    InfoRow(
                        label = stringResource(R.string.set_about_identity_label),
                        value = stringResource(R.string.set_about_identity_value)
                    )
                    InfoRow(
                        label = stringResource(R.string.set_about_architecture_label),
                        value = "Clean Architecture (Domain / Application / Ports / Infrastructure)"
                    )
                    // TRUTH FIX (ADR-6 slice 1): reads the single source of
                    // truth — the card previously hardcoded "Room v12" while
                    // the database had already reached v17.
                    InfoRow(
                        label = stringResource(R.string.set_about_database_label),
                        value = stringResource(
                            R.string.set_about_database_value,
                            AppDatabase.SCHEMA_VERSION
                        )
                    )
                    InfoRow(
                        label = stringResource(R.string.set_about_privacy_label),
                        value = if (screenshotProtection) {
                            stringResource(R.string.set_about_privacy_on)
                        } else stringResource(R.string.set_about_privacy_off)
                    )
                    InfoRow(
                        label = stringResource(R.string.set_about_engine_label),
                        value = stringResource(R.string.set_about_engine_value)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.set_about_honesty_principle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    // PHASE 5 (P5-F4 §4.4.C): the rename dialog — STATELESS; the draft lives in
    // SettingsViewModel (survives recreation and the dialog's own lifetime);
    // a rejection stays inline with its reason and the draft is kept.
    val renameTargetId = settingsState.renamingWorkspaceId
    val renameTargetName = allWorkspaces.firstOrNull { it.id == renameTargetId }?.name
    if (renameTargetId != null && renameTargetName != null) {
        com.example.presentation.ui.components.RenameWorkspaceDialog(
            initialName = renameTargetName,
            draft = settingsState.renameDraft ?: renameTargetName,
            rejectionKey = settingsState.renameRejection,
            onDraftChange = settingsViewModel::updateRenameDraft,
            onConfirm = { settingsViewModel.renameWorkspace(renameTargetId, it) },
            onDismiss = { settingsViewModel.startRename(null) }
        )
    }
    if (createWorkspaceOpen) {
        CreateWorkspaceSettingsDialog(
            onConfirm = { name, description ->
                settingsViewModel.createWorkspace(name, description)
                createWorkspaceOpen = false
            },
            onDismiss = { createWorkspaceOpen = false }
        )
    }
}

// ---------------------------------------------------------------------------
// Category chrome — the conventional settings row
// ---------------------------------------------------------------------------

/**
 * One settings category: a circular icon tile, the title, a one-line
 * summary (the conventional pattern — the user knows what a section
 * governs BEFORE opening it), an optional trailing control (a switch that
 * IS the preference), and the expand/collapse chevron. One category is
 * open at a time.
 */
@Composable
private fun SettingsCategory(
    icon: ImageVector,
    title: String,
    summary: String,
    tag: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag(tag),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // The conventional circular icon tile.
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                if (summary.isNotBlank()) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (trailing != null) {
                trailing()
            }
            Icon(
                imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = if (expanded) {
                    stringResource(R.string.set_section_hide)
                } else stringResource(R.string.set_section_show),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                content()
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

/** An honest, non-fabricated state note for capability-less categories. */
@Composable
private fun HonestNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** A deep link to the surface that actually owns the capability. */
@Composable
private fun DeepLinkRow(label: String, tag: String, onClick: () -> Unit) {
    Spacer(modifier = Modifier.height(6.dp))
    TextButton(onClick = onClick, modifier = Modifier.testTag(tag)) {
        Text(label, fontWeight = FontWeight.Bold)
    }
}

/** A subtle divider used inside expanded sections. */
@Composable
private fun HorizontalRule() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    )
}

/**
 * A conventional radio settings row (label + hint + radio).
 *
 * The ROW is the single selectable semantics node: [selectable] with
 * [Role.RadioButton] carries the selected state, the role and the click
 * action on the tagged node. The inner [RadioButton] is a pure indicator
 * (`onClick = null`) so it never introduces a competing click target or a
 * second selectable node — one control for TalkBack, and the D-5 device
 * pin can assert the row's `SemanticsProperties.Selected` directly.
 */
@Composable
private fun SettingsRadioRow(
    label: String,
    hint: String,
    selected: Boolean,
    tag: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick
            )
            .padding(vertical = 2.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(modifier = Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    selected -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurface
                }
            )
            if (hint.isNotBlank()) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * A conventional switch settings row (label + hint + switch) — the
 * screenshot-protection row's structure, extracted for the Step 2
 * navigation toggles (the same visual language as every other setting).
 */
@Composable
private fun SettingsSwitchRow(
    label: String,
    hint: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium
            )
            if (hint.isNotBlank()) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

// ---------------------------------------------------------------------------
// Existing sub-composables (kept from the slice-1 redesign)
// ---------------------------------------------------------------------------

@Composable
private fun PolicyGroupHeader(icon: ImageVector, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold
        )
    }
}

/** Redesigned workspace row: structured info + active badge + chevron. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WorkspaceCard(
    workspaceName: String,
    workspaceDescription: String,
    networkPolicyLabel: String,
    projectLabel: String,
    isActive: Boolean,
    isSwitching: Boolean,
    onClick: () -> Unit,
    /** PHASE 5 (P5-F4 §4.4.C): opens the rename dialog for this workspace. */
    onRename: () -> Unit = {}
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clickable(enabled = !isActive, onClick = onClick)
            .testTag("workspace_card_$workspaceName"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = workspaceName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    if (isActive) {
                        StatusBadge(
                            stringResource(R.string.set_workspace_active_badge),
                            MaterialTheme.colorScheme.primary,
                            filled = false
                        )
                    } else if (isSwitching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }
                if (workspaceDescription.isNotBlank()) {
                    Text(
                        text = workspaceDescription,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge(networkPolicyLabel, MaterialTheme.colorScheme.secondary, filled = false)
                    StatusBadge(projectLabel, MaterialTheme.colorScheme.outline, filled = false)
                }
            }
            // PHASE 5 (§4.4.C): rename — identity and content never change.
            IconButton(
                onClick = onRename,
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .testTag("btn_rename_workspace_$workspaceName")
            ) {
                Icon(
                    Icons.Default.Edit,
                    contentDescription = stringResource(R.string.ws_rename_action_cd, workspaceName),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (!isActive) {
                Icon(
                    Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun PolicyOptionRow(
    label: String,
    hint: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(modifier = Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface
            )
            if (hint.isNotBlank()) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CreateWorkspaceSettingsDialog(
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.set_workspace_dialog_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.set_workspace_dialog_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.shell_dialog_workspace_desc_label)) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim(), description.trim()) },
                enabled = name.isNotBlank()
            ) { Text(stringResource(R.string.action_create), fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
