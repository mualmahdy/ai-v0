package com.example

import android.app.Application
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
}
