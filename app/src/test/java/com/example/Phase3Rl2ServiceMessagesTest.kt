package com.example

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.example.domain.core.uitext.ServiceMessage
import com.example.domain.core.uitext.ServiceMessageCodec
import com.example.presentation.state.UiText
import com.example.presentation.state.UiTextCodec
import com.example.presentation.ui.format.uiStringDecoded
import kotlinx.coroutines.runBlocking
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

    /**
     * ACTIVATION (R-L2 batch 2): the REAL EncryptedSecretStorageAdapter under
     * Robolectric — the Android Keystore is absent, so the S-2 fail-closed
     * path fires and the diagnostic the ProvidersViewModel surfaces must be
     * the DURABLE ENVELOPE of a stable sec_* key (exactly what the snackbar
     * resolves through the decode seam), never a free Arabic literal and
     * never an empty string.
     */
    @Test
    fun `the real vault emits the envelope on the keystore-unavailable failure`() = runBlocking {
        val adapter = com.example.infrastructure.security.EncryptedSecretStorageAdapter(
            context = appContext,
            prefsName = "rl2_activation_probe_prefs"
        )
        val outcome = adapter.storeSecret("probe_alias", "probe-secret-value")
        assertTrue("the keystore-unavailable path must fail closed (S-2)", outcome is com.example.domain.core.Outcome.Error)
        outcome as com.example.domain.core.Outcome.Error
        val diagnostic = outcome.diagnosticMessage
        val decoded = ServiceMessageCodec.decode(diagnostic)
        assertTrue(
            "the vault diagnostic must be the durable envelope, got: $diagnostic",
            decoded != null && decoded.key in setOf(
                "sec_store_keystore_unavailable",
                "sec_store_encrypt_failed"
            )
        )
        // And the envelope resolves in BOTH locales through the display seam.
        assertTrue(uiStringDecoded(arContext, diagnostic).isNotBlank())
        assertNotEquals(
            "the resolved diagnostic must follow the display locale",
            uiStringDecoded(arContext, diagnostic),
            uiStringDecoded(enContext, diagnostic)
        )
    }

    /**
     * The SPAN contract (batch 2): composed user-facing strings may carry
     * envelopes MID-STRING (the transfer report's joined details, the verify
     * wrapper) and as NESTED string ARGUMENTS — every well-formed span
     * resolves in place, the surrounding composed text stays verbatim, and
     * honest text never decodes.
     */
    @Test
    fun `the span walk resolves embedded envelopes and nested envelope arguments`() {
        // 1. mid-string envelope: "… (…envelope…) tail" — resolves in place
        val inner = ServiceMessageCodec.encode("transfer_count_tasks", listOf(3, 2))
        val wrapped = "فشل التحقق بعد الاستيراد — أُلغي الاستيراد بالكامل ولم يتبقَّ أي حالة جزئية. ($inner)"
        assertEquals(
            "فشل التحقق بعد الاستيراد — أُلغي الاستيراد بالكامل ولم يتبقَّ أي حالة جزئية. " +
                "(" + arContext.getString(id("transfer_count_tasks"), 3, 2) + ")",
            uiStringDecoded(arContext, wrapped)
        )
        // 2. multiple envelopes joined by a composed separator — each resolves
        val joined = ServiceMessageCodec.encode("transfer_import_success", listOf("مشروع العرض")) +
            " — " + ServiceMessageCodec.encode("transfer_rag_unavailable", listOf(7))
        assertEquals(
            arContext.getString(id("transfer_import_success"), "مشروع العرض") +
                " — " + arContext.getString(id("transfer_rag_unavailable"), 7),
            uiStringDecoded(arContext, joined)
        )
        // 3. two envelopes touching with NO separator — the greedy walk must
        //    not let the first envelope swallow the second (the second
        //    marker's key is not a typed field, so the first ends at its own
        //    terminator).
        val touching = ServiceMessageCodec.encode("sec_delete_failed", listOf("a")) +
            ServiceMessageCodec.encode("transfer_count_sessions", listOf(1, 2))
        assertEquals(
            arContext.getString(id("sec_delete_failed"), "a") +
                arContext.getString(id("transfer_count_sessions"), 1, 2),
            uiStringDecoded(arContext, touching)
        )
        // 4. a NESTED envelope riding a string ARGUMENT (the verify wrapper's
        //    detail argument) — uiString resolves it through the decode seam
        //    before formatting, so the template receives the localized inner
        //    text, never the envelope itself.
        val nested = com.example.presentation.ui.format.uiString(
            arContext,
            UiText.Res("transfer_verify_failed", listOf(inner))
        )
        assertEquals(
            arContext.getString(
                id("transfer_verify_failed"),
                arContext.getString(id("transfer_count_tasks"), 3, 2)
            ),
            nested
        )
    }

    /**
     * The TRANSFER channel parity (batch 2): every transfer_* key resolves
     * in BOTH locales, is genuinely translated (AR != EN), and carries the
     * SAME positional-argument count on both faces (a mismatched set would
     * crash at format time) — the D-12 parity rule applied to the service
     * channel, enforced against the merged resource table.
     */
    @Test
    fun `every transfer key resolves in both locales with matching format arguments`() {
        val transferKeys = listOf(
            "transfer_project_not_found", "transfer_export_success", "transfer_export_exception",
            "transfer_unsafe_entry", "transfer_entry_count_exceeded", "transfer_entry_too_large",
            "transfer_missing_manifest", "transfer_manifest_too_large", "transfer_invalid_manifest",
            "transfer_unsupported_schema", "transfer_incompatible_app", "transfer_manifest_hash_mismatch",
            "transfer_missing_manifest_digest", "transfer_secrets_not_excluded",
            "transfer_missing_project_json", "transfer_invalid_project_json",
            "transfer_files_zip_hash_mismatch", "transfer_unsafe_path",
            "transfer_files_entry_count_exceeded", "transfer_declared_file_missing",
            "transfer_content_hash_mismatch", "transfer_count_contract_mismatch",
            "transfer_file_count_contract_mismatch", "transfer_archive_corrupt",
            "transfer_invalid_package", "transfer_import_cancelled", "transfer_verify_failed",
            "transfer_rag_unavailable", "transfer_rag_rebuild_failed", "transfer_import_exception",
            "transfer_project_row_missing", "transfer_verify_file_count_mismatch",
            "transfer_verify_file_hash_mismatch", "transfer_count_knowledge",
            "transfer_count_sessions", "transfer_count_tasks", "transfer_count_artifacts",
            "transfer_count_turns", "transfer_source_project_not_found", "transfer_clone_failed",
            "transfer_clone_success", "transfer_same_workspace", "transfer_move_import_failed",
            "transfer_move_verify_failed", "transfer_move_success", "transfer_snapshot_not_found",
            "transfer_snapshot_payload_missing", "transfer_snapshot_hash_mismatch",
            "transfer_snapshot_restore_failed", "transfer_snapshot_restore_success",
            "transfer_conflict", "transfer_import_success", "transfer_compat_available",
            "transfer_compat_missing"
        )
        for (key in transferKeys) {
            val resId = id(key)
            assertTrue("the AR default table must define '$key'", resId != 0)
            val ar = arContext.getString(resId)
            val en = enContext.getString(resId)
            assertNotEquals("'$key' must be genuinely translated (AR != EN)", ar, en)
            assertEquals(
                "'$key' must carry the same positional arguments on both faces",
                countArgs(ar), countArgs(en)
            )
        }
    }

    /**
     * THE RAW-CHANNEL MACHINE CONTRACT (the documented ExecutionService
     * exclusion, pinned): the task-level errorDescription channel stays RAW
     * (Arabic + machine codes) because the LEARNING loop consumes it by
     * keyword — ObservationService's reward classification (contains
     * حظر/رفض) and OutcomeService's outcome classification (contains
     * unavailable/denied/…) read the persisted text. This test pins that
     * contract so no future R-L2 wave can envelope this channel without
     * first changing these machine readers — the D-12 contains() precedent,
     * extended with executable evidence.
     */
    @Test
    fun `the execution error channel stays raw - the reward loop consumes its keywords`() {
        val observationService = com.example.application.observation.ObservationService()
        val action = com.example.domain.core.decision.DecisionAction(
            type = com.example.domain.core.decision.DecisionActionType.EXECUTE_TOOL
        )
        // The two denial texts ExecutionService emits today (SECURITY_DENIED
        // and ADMISSION_DENIED) carry the keyword the reward loop reads:
        val securityDenied = "تم رفض استدعاء الأداة وفقاً لسياسة الأمان: policy"
        val admissionDenied = "رفضت بوابة القبول تنفيذ 'tool'"
        for (denial in listOf(securityDenied, admissionDenied)) {
            val observation = observationService.createObservation(
                action = action,
                result = com.example.application.execution.ExecutionResult(
                    isSuccess = false,
                    errorDescription = denial
                )
            )
            assertEquals(
                "a denial-shaped raw errorDescription must stay the BLOCKED reward (-0.9)",
                -0.9f,
                observation.feedbackReward,
                0.0001f
            )
        }
        // An ENVELOPE in the same channel would NOT match the keyword — the
        // exact regression this exclusion prevents (documented, not applied):
        val enveloped = ServiceMessageCodec.encode("sec_store_keystore_unavailable")
        val observation = observationService.createObservation(
            action = action,
            result = com.example.application.execution.ExecutionResult(
                isSuccess = false,
                errorDescription = enveloped
            )
        )
        assertEquals(
            "an enveloped denial would silently downgrade to the generic failure reward",
            -0.6f,
            observation.feedbackReward,
            0.0001f
        )
    }
}
