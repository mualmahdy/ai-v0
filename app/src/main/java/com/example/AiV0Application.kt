package com.example

import android.app.Application
import com.example.application.language.AppLanguageController
import com.example.infrastructure.preferences.LanguageSettingsDataStore
import com.example.infrastructure.preferences.NavigationSettingsDataStore
import com.example.presentation.di.AppContainer

/**
 * ============================================================================
 * AiV0Application — the process-wide OWNER of the app-lifetime resources
 * (STEP 1 final stabilization, Workstream A)
 * ============================================================================
 *
 * WHY THIS CLASS EXISTS — the "multiple DataStores active for the same file"
 * crash the instrumentation logs showed for `theme_settings.preferences_pb`
 * and `privacy_settings.preferences_pb`:
 *
 * MainActivity used to construct its OWN `AppContainer` (`by lazy`), and the
 * container constructs the theme/privacy DataStores. On Activity recreation
 * (rotation, config change, don't-keep-activities) the NEW Activity built a
 * SECOND container → a SECOND DataStore for the SAME file → androidx.datastore
 * (1.1.7, `OkioStorage.createConnection`) throws
 * `IllegalStateException: There are multiple DataStores active for the same
 * file` on the new store's FIRST use — which is exactly MainActivity.onCreate
 * (the blocking screenshot-protection read) and the first composition (the
 * theme-mode collection).
 *
 * THE RULE THIS TYPE ENFORCES (the owner-approved ownership principle):
 * resources whose lifetime is the APPLICATION'S lifetime are owned by the
 * Application, not by individual Activities. One process = one AppContainer =
 * one DataStore owner per file. Activity recreation borrows the SAME
 * container; destroying an Activity never closes resources a future Activity
 * still needs; nothing is re-created per Activity.
 *
 * This is NOT a random singleton / static global: the Application instance is
 * created and owned by the Android framework, has an explicit lifecycle
 * (process lifetime), and is the single composition root Android itself
 * guarantees. The container stays lazily constructed (first real consumer),
 * exactly like the old Activity-lazy — only the OWNER changed.
 *
 * Test note: Robolectric instantiates this class from the merged manifest
 * (each test environment gets its own Application instance, hence its own
 * container), and the androidTest suites boot the real MainActivity on the
 * real Application — the ownership contract is identical in all environments.
 */
class AiV0Application : Application() {

    /** The ONE process-wide dependency container (lazily built, never rebuilt). */
    val appContainer: AppContainer by lazy { AppContainer(this) }

    /**
     * STEP 2 (navigation modes, D-14) — the NAVIGATION settings store (the
     * shell policy: the frozen three modes + their per-mode toggles), owned
     * by the Application exactly like the container itself (THE ownership
     * rule this class enforces: process-lifetime resources are owned here,
     * never by an Activity). One file-scoped DataStore
     * (navigation_settings.preferences_pb), one owner per process — an
     * Activity recreation borrows the SAME instance, so no second store on
     * the same file can ever exist.
     *
     * The DataStore actor runs in the CONTAINER's owned applicationScope
     * (not an unmanaged scope): the deterministic teardown path the
     * Workstream A tests rely on cancels that scope, which completes this
     * actor and releases the file exactly like every other container-owned
     * store.
     *
     * Declared here rather than inside AppContainer on purpose: the
     * container's file is shared by every feature seam (3000+ lines); a
     * chrome-policy store whose only consumer is the shell/MainActivity
     * keeps the Step 2 diff minimal and reviewable, with the SAME
     * lifetime semantics (Application ownership + the container's scope).
     */
    val navigationSettings: NavigationSettingsDataStore by lazy {
        NavigationSettingsDataStore(
            dataStoreFile = java.io.File(filesDir, NavigationSettingsDataStore.FILE_NAME),
            scope = appContainer.applicationScope
        )
    }

    /**
     * PHASE 3 (D-16 / OD-05) — the LANGUAGE policy store, owned by the
     * Application exactly like the container and the navigation store
     * (THE ownership rule this class enforces: process-lifetime resources
     * are owned here, never by an Activity — one file-scoped DataStore,
     * one owner per process, so an Activity recreation borrows the SAME
     * instance and no second store on the same file can ever exist).
     *
     * Role per API level: on 24–32 this store IS the persisted manual
     * language choice (no framework storage there); on 33+ the FRAMEWORK
     * persists per-app locales (system storage owns the truth) and the
     * controller reads the policy from it — this store is the API 24–32
     * authority only. MainActivity's attachBaseContext does a one-time
     * blocking read through the controller (the screenshot-protection
     * precedent) — the store actor runs in the container's owned scope
     * like every other chrome-policy store here.
     */
    val languageSettings: LanguageSettingsDataStore by lazy {
        LanguageSettingsDataStore(
            dataStoreFile = java.io.File(filesDir, LanguageSettingsDataStore.FILE_NAME),
            scope = appContainer.applicationScope
        )
    }

    /**
     * PHASE 3 (D-16 / OD-05) — the app-language application controller
     * (API 33+ official per-app language / API 24–32 compat mechanism —
     * see its class doc). Process-owned for the same reason as every
     * store above: the Activity borrows it, the Application owns it.
     */
    val appLanguageController: AppLanguageController by lazy {
        AppLanguageController(this, languageSettings)
    }
}
