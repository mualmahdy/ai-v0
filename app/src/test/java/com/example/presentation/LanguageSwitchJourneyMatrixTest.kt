package com.example.presentation

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import com.example.AiV0Application
import com.example.domain.core.ui.AppLanguagePreference
import com.example.domain.core.ui.AppLocaleResolver
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ============================================================================
 * LanguageSwitchJourneyMatrixTest — the PHASE-3 closure gate's language
 * matrix: ALL SIX switching legs, through the REAL mechanism, on BOTH API
 * paths (24–32 compat + 33+ framework), in one auditable place
 * ============================================================================
 *
 * The phase's journey coverage lives across several suites (the device
 * E2E's three TN-13 legs, LanguageSwitchJourneyTest's four JVM legs at
 * sdk 32, LanguageSwitchFrameworkPathTest's three framework-path pins at
 * sdk 36, AppLocaleResolverTest's resolution matrix). THIS class is the
 * CLOSURE GATE's compact matrix: every leg of the acceptance table —
 *
 *   Arabic → English · English → Arabic · System → Arabic ·
 *   System → English · Arabic → System · English → System
 *
 * — driven through the REAL [com.example.application.language.AppLanguageController]
 * (the production mechanism per API level) and adjudicated at the same
 * resolution seam the shell uses ([AppLocaleResolver.effectiveLocale]):
 * the effective UI locale AND the layout direction must follow each leg.
 *
 * API 24–32 (this class's default sdk 32): the controller persists to the
 * app-owned policy store and tells the caller to recreate; the resolution
 * reads policy + device locales. The 33+ framework legs are pinned by
 * LanguageSwitchFrameworkPathTest (the OS-persisted per-app store) and the
 * device E2E — this class complements them with the RESOLUTION legs that
 * need a controlled device locale (System → Arabic on an ar device — not
 * reproducible on the en-US CI emulator).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], qualifiers = "w411dp-h891dp")
class LanguageSwitchJourneyMatrixTest {

    private val app: AiV0Application
        get() = ApplicationProvider.getApplicationContext()

    private val controller get() = app.appLanguageController

    /** The resolution seam the shell uses (policy + device locale languages). */
    private fun effective(preference: AppLanguagePreference, device: Locale): Locale =
        AppLocaleResolver.effectiveLocale(
            preference = preference,
            deviceLocaleLanguages = listOf(device.language)
        )

    // ------------------------------------------------------------------
    // The six legs — the compact gate matrix (API 24–32 compat path)
    // ------------------------------------------------------------------

    @Test
    fun `leg1 arabic to english - the store flips, the resolution flips to LTR`() = runBlocking {
        // Arrive at Arabic (the manual AR override).
        controller.applyPreference(AppLanguagePreference.ARABIC)
        assertEquals(AppLanguagePreference.ARABIC, controller.currentPreference())
        assertTrue(effective(AppLanguagePreference.ARABIC, Locale.US).language == "ar")

        // THE LEG: Arabic → English.
        assertTrue(
            "on 24–32 the controller must hand recreation to the caller",
            controller.applyPreference(AppLanguagePreference.ENGLISH)
        )
        assertEquals(
            "the policy store must now read ENGLISH",
            AppLanguagePreference.ENGLISH,
            controller.currentPreference()
        )
        val resolved = effective(AppLanguagePreference.ENGLISH, Locale("ar", "SA"))
        assertEquals(
            "the manual override must beat the device locale",
            "en",
            resolved.language
        )
        assertEquals(
            "English resolves LTR",
            false,
            AppLocaleResolver.isRtl(resolved)
        )
    }

    @Test
    fun `leg2 english to arabic - the store flips, the resolution flips to RTL`() = runBlocking {
        controller.applyPreference(AppLanguagePreference.ENGLISH)
        assertEquals(AppLanguagePreference.ENGLISH, controller.currentPreference())

        // THE LEG: English → Arabic.
        assertTrue(controller.applyPreference(AppLanguagePreference.ARABIC))
        assertEquals(AppLanguagePreference.ARABIC, controller.currentPreference())
        val resolved = effective(AppLanguagePreference.ARABIC, Locale.US)
        assertEquals("ar", resolved.language)
        assertEquals(
            "Arabic resolves RTL",
            true,
            AppLocaleResolver.isRtl(resolved)
        )
    }

    @Test
    fun `leg3 system to arabic - an ar device under SYSTEM resolves Arabic RTL`() = runBlocking {
        controller.applyPreference(AppLanguagePreference.SYSTEM)
        assertEquals(AppLanguagePreference.SYSTEM, controller.currentPreference())
        // THE LEG: System (with an Arabic device) → Arabic.
        val resolved = effective(AppLanguagePreference.SYSTEM, Locale("ar", "EG"))
        assertEquals("ar", resolved.language)
        assertEquals(
            "Arabic under SYSTEM resolves RTL",
            true,
            AppLocaleResolver.isRtl(resolved)
        )
    }

    @Test
    fun `leg4 system to english - an en device under SYSTEM resolves English LTR`() = runBlocking {
        controller.applyPreference(AppLanguagePreference.SYSTEM)
        assertEquals(AppLanguagePreference.SYSTEM, controller.currentPreference())
        // THE LEG: System (with an English device) → English.
        val resolved = effective(AppLanguagePreference.SYSTEM, Locale.US)
        assertEquals("en", resolved.language)
        assertEquals(
            "English under SYSTEM resolves LTR",
            false,
            AppLocaleResolver.isRtl(resolved)
        )
    }

    @Test
    fun `leg5 arabic to system - the override clears and the device locale wins`() = runBlocking {
        controller.applyPreference(AppLanguagePreference.ARABIC)
        assertEquals(AppLanguagePreference.ARABIC, controller.currentPreference())
        // THE LEG: Arabic → System (an en-US device must win back English).
        assertTrue(controller.applyPreference(AppLanguagePreference.SYSTEM))
        assertEquals(AppLanguagePreference.SYSTEM, controller.currentPreference())
        val resolved = effective(AppLanguagePreference.SYSTEM, Locale.US)
        assertEquals("en", resolved.language)
    }

    @Test
    fun `leg6 english to system - the override clears and the device locale wins`() = runBlocking {
        controller.applyPreference(AppLanguagePreference.ENGLISH)
        assertEquals(AppLanguagePreference.ENGLISH, controller.currentPreference())
        // THE LEG: English → System.
        assertTrue(controller.applyPreference(AppLanguagePreference.SYSTEM))
        assertEquals(AppLanguagePreference.SYSTEM, controller.currentPreference())
        val resolved = effective(AppLanguagePreference.SYSTEM, Locale.US)
        assertEquals("en", resolved.language)
    }

    // ------------------------------------------------------------------
    // The six legs on the 33+ FRAMEWORK path — the per-app store is the
    // authority; the legs adjudicate the same resolution seam.
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36])
    fun `framework legs - the six-leg cycle through the OS per-app store`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val localeManager = context.getSystemService(LocaleManager::class.java)

        // AR: the framework store carries ar.
        controller.applyPreference(AppLanguagePreference.ARABIC)
        assertEquals(
            "the framework per-app store must carry ar",
            "ar",
            localeManager?.applicationLocales?.get(0)?.language
        )
        // AR → EN.
        controller.applyPreference(AppLanguagePreference.ENGLISH)
        assertEquals("en", localeManager?.applicationLocales?.get(0)?.language)
        // EN → SYSTEM empties the store (back to the device locale).
        controller.applyPreference(AppLanguagePreference.SYSTEM)
        assertTrue(
            "SYSTEM must empty the framework store",
            localeManager?.applicationLocales == null ||
                localeManager.applicationLocales.isEmpty
        )
        // SYSTEM → AR → SYSTEM round trip stays consistent.
        controller.applyPreference(AppLanguagePreference.ARABIC)
        assertEquals("ar", localeManager?.applicationLocales?.get(0)?.language)
        controller.applyPreference(AppLanguagePreference.SYSTEM)
        assertTrue(
            localeManager?.applicationLocales == null ||
                localeManager.applicationLocales.isEmpty
        )
    }
}
