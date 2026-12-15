package com.example

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.example.domain.core.uitext.ServiceMessage
import com.example.domain.core.uitext.ServiceMessageCodec
import com.example.presentation.state.UiText
import com.example.presentation.state.UiTextCodec
import com.example.presentation.ui.format.uiStringDecoded
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

/**
 * ============================================================================
 * Phase3Rl2ServiceMessagesTest — the R-L2 service-channel contract
 * (Phase 3, D-16 — batch 1: EncryptedSecretStorageAdapter)
 * ============================================================================
 *
 * The readiness-audit rule R-L2 closes in documented independent tasks;
 * this is the first one. The service writes its user-facing diagnostics as
 * DURABLE ENVELOPES (ServiceMessageCodec.encode of a stable resource key)
 * into its existing String fields — no Room migration, no signature change,
 * legacy plain rows render verbatim. These tests pin the contract halves
 * that are MECHANISM-level (the activation commit adds the live-service
 * emission test alongside EncryptedSecretStorageAdapter's envelopes):
 *
 *  1. every R-L2 key resolves in BOTH locales and is genuinely translated
 *     (AR != EN) — the D-12 parity rule applied to the service channel;
 *  2. positional format arguments match across the two faces;
 *  3. the domain codec and the wave-2 UiTextCodec adapter are byte-identical
 *     (ONE format by construction — pinned, not assumed);
 *  4. the display seam resolves envelopes, keeps machine prefixes, and
 *     leaves honest text untouched (the collision guard, seam-side).
 */
@RunWith(RobolectricTestRunner::class)
class Phase3Rl2ServiceMessagesTest {

    private val appContext: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun contextFor(locale: Locale): Context =
        appContext.createConfigurationContext(Configuration().apply { setLocale(locale) })

    private val arContext get() = contextFor(Locale("ar"))
    private val enContext get() = contextFor(Locale("en"))

    private fun id(name: String): Int =
        appContext.resources.getIdentifier(name, "string", appContext.packageName)

    private val noArgKeys = listOf(
        "sec_store_keystore_unavailable",
        "sec_get_keystore_unavailable"
    )
    private val oneArgKeys = listOf(
        "sec_store_encrypt_failed",
        "sec_get_decrypt_failed",
        "sec_delete_failed"
    )

    @Test
    fun `every R-L2 key resolves in both locales and is genuinely translated`() {
        for (key in noArgKeys + oneArgKeys) {
            val resId = id(key)
            assertTrue("the AR default table must define '$key'", resId != 0)
            val ar = arContext.getString(resId)
            val en = enContext.getString(resId)
            assertNotEquals("'$key' must be genuinely translated (AR != EN)", ar, en)
            assertTrue("'$key' AR must stay non-empty", ar.isNotBlank())
            assertTrue("'$key' EN must stay non-empty", en.isNotBlank())
        }
    }

    @Test
    fun `format arguments match across the two faces`() {
        for (key in oneArgKeys) {
            assertEquals("'${key}' must carry one positional argument in AR", 1, countArgs(arContext.getString(id(key))))
            assertEquals("'${key}' must carry one positional argument in EN", 1, countArgs(enContext.getString(id(key))))
        }
        for (key in noArgKeys) {
            assertEquals("'${key}' must carry no positional arguments in AR", 0, countArgs(arContext.getString(id(key))))
            assertEquals("'${key}' must carry no positional arguments in EN", 0, countArgs(enContext.getString(id(key))))
        }
    }

    private fun countArgs(template: String): Int {
        val positions = Regex("%(\\d+)[$]s").findAll(template).map { it.groupValues[1].toInt() }.toList()
        return if (positions.isEmpty()) 0 else positions.max()
    }

    @Test
    fun `the domain codec and the wave-2 UiTextCodec adapter are byte-identical`() {
        // ONE format by construction — pinned here, not assumed: for every
        // arg shape, the domain codec and the presentation adapter must
        // produce the SAME bytes, and each must decode the other's output.
        val cases = listOf(
            listOf<Any>(),
            listOf<Any>("plain"),
            listOf<Any>("with·nul-free text", 42),
            listOf<Any>(7L, 3.5, "mixed", 11)
        )
        for (args in cases) {
            val domain = ServiceMessageCodec.encode("probe_key", args)
            val wave2 = UiTextCodec.encode(UiText.Res("probe_key", args))
            assertEquals("the two codecs must agree byte-for-byte (args=$args)", domain, wave2)
            assertEquals(
                ServiceMessage("probe_key", args),
                ServiceMessageCodec.decode(domain)
            )
            val decodedUi = UiTextCodec.decode(wave2)
            assertTrue("the adapter must decode the domain envelope", decodedUi is UiText.Res)
            assertEquals("probe_key", (decodedUi as UiText.Res).key)
        }
        // the Joined guard stays the adapter's own honest contract:
        var threw = false
        try {
            UiTextCodec.encode(UiText.Joined(listOf(UiText.Raw("a"))))
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue("UiText.Joined must stay runtime-only (the loud guard)", threw)
    }

    @Test
    fun `the display seam resolves envelopes, keeps machine prefixes, and leaves honest text verbatim`() {
        // 1. pure envelope -> fully localized
        val pure = ServiceMessageCodec.encode("sec_delete_failed", listOf("boom"))
        assertEquals(
            appContext.getString(id("sec_delete_failed"), "boom"),
            uiStringDecoded(appContext, pure)
        )
        // 2. machine prefix + envelope tail -> prefix kept, tail resolved
        val mixed = "[CODE] " + ServiceMessageCodec.encode("sec_store_keystore_unavailable")
        assertEquals(
            "[CODE] " + appContext.getString(id("sec_store_keystore_unavailable")),
            uiStringDecoded(appContext, mixed)
        )
        // 3. plain legacy text -> verbatim
        assertEquals("نص قديم عادي يُعرض حرفياً", uiStringDecoded(appContext, "نص قديم عادي يُعرض حرفياً"))
        // 4. honest text merely mentioning the marker (no terminator, not
        //    envelope-shaped) -> verbatim (the codec's collision guard)
        val mention = "honest text @@uires@@ mention without any terminator"
        assertEquals(mention, uiStringDecoded(appContext, mention))
    }
}
