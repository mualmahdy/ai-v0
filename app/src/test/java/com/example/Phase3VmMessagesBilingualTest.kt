package com.example

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * ============================================================================
 * Phase3VmMessagesBilingualTest — the VM-message wave's parity gate
 * ============================================================================
 *
 * PHASE 3 CLOSURE (the audit's §4-2 wave): the seven ViewModels' user-facing
 * messages (Budget / Projects / Files / Governance / Agents / Workflows /
 * Sessions) + the application-layer channels that feed their editor and
 * rejection surfaces (MoneyInput / FxRateInput / ProjectRuntimeService /
 * SessionExportService package reasons) were extracted to stable keys in
 * values/strings_vm_messages.xml (+ EN faces in values-en/). This gate pins:
 *
 *  1. every key of the wave's families resolves in BOTH locales (an EN UI
 *     never falls back to the AR default — the audit's leak rule);
 *  2. every key is GENUINELY translated (AR != EN);
 *  3. no EN face leaks Arabic script (the honest no-fallback proof, per
 *     key — stronger than a spot check);
 *  4. every positional format-argument set is IDENTICAL across the faces
 *     (a mixed-argument copy would crash or garble at format time);
 *  5. the AR faces are BYTE-IDENTICAL to the previous in-code literals
 *     (the wave's honesty rule — extraction never rewrites copy) for a
 *     representative sample spanning every family.
 */
@RunWith(RobolectricTestRunner::class)
class Phase3VmMessagesBilingualTest {

    private val appContext: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun contextFor(locale: Locale): Context =
        appContext.createConfigurationContext(Configuration().apply { setLocale(locale) })

    private val arContext get() = contextFor(Locale("ar"))
    private val enContext get() = contextFor(Locale("en"))

    private fun id(name: String): Int =
        appContext.resources.getIdentifier(name, "string", appContext.packageName)

    private fun ar(name: String): String {
        val resId = id(name)
        assertTrue("the AR default table must define '$name'", resId != 0)
        return arContext.getString(resId)
    }

    private fun en(name: String): String {
        val resId = id(name)
        assertTrue("the EN table must define '$name'", resId != 0)
        return enContext.getString(resId)
    }

    /** The wave's key families (values/strings_vm_messages.xml). */
    private val prefixes = listOf(
        "sess_vm_", "wf_vm_", "agents_vm_", "gov_vm_", "files_vm_",
        "proj_vm_", "proj_rt_", "money_input_", "fx_input_",
        "budget_vm_", "transfer_session_", "transfer_pkg_"
    )

    private val waveKeys: List<String> by lazy {
        val fields = com.example.R.string::class.java.fields
        prefixes.flatMap { prefix ->
            fields.map { it.name }.filter { it.startsWith(prefix) }
        }.distinct().sorted()
    }

    private fun placeholders(text: String): Set<String> =
        Regex("%\\d+\\$[sd]").findAll(text).map { it.value }.toSet()

    // ------------------------------------------------------------------
    // 1 + 2 + 3 + 4 — the full-table gate
    // ------------------------------------------------------------------

    @Test
    fun `every VM-message key resolves in both locales and is genuinely translated`() {
        assertTrue(
            "the wave's table must be present (found ${waveKeys.size} keys)",
            waveKeys.size >= 170
        )
        waveKeys.forEach { key ->
            val arFace = ar(key)
            val enFace = en(key)
            assertNotEquals(
                "'$key' must carry a REAL EN translation (AR != EN)",
                arFace,
                enFace
            )
            assertTrue(
                "'$key' must not leak Arabic script into its EN face " +
                    "(found '${enFace.take(40)}…')",
                !Regex("[\\u0600-\\u06FF]").containsMatchIn(enFace)
            )
        }
    }

    @Test
    fun `every VM-message format argument set matches across the two faces`() {
        waveKeys.forEach { key ->
            assertEquals(
                "'$key' must keep the SAME positional argument set in both locales",
                placeholders(ar(key)),
                placeholders(en(key))
            )
        }
    }

    // ------------------------------------------------------------------
    // 5 — the AR faces are byte-identical to the previous in-code literals
    //     (one sample per family, spanning state banners, errors, and the
    //     composed-outcome keys the screens key behavior on)
    // ------------------------------------------------------------------

    @Test
    fun `the AR faces are byte-identical to the previous in-code literals`() {
        val previousLiterals: Map<String, String> = mapOf(
            // Sessions
            "sess_vm_delete_failed" to "تعذّر حذف الجلسة: %1\$s — لم يُحذف شيء.",
            // Workflows
            "wf_vm_saved_to_library" to "تم حفظ خطة العمل في المكتبة (الإصدار محفوظ ويُحرَّر لاحقاً).",
            // Agents
            "agents_vm_created" to "تم إنشاء الوكيل «%1\$s» وحفظه في السجل الدائم — جاهز للتنفيذ.",
            "agents_vm_edit_canonical_refused" to "لا يمكن تعديل الوكيل المنصّي «%1\$s» — تعريفات المنصة تُوحَّد مركزياً عند التهيئة. أنشئ نسخة خاصة بك إن أردت تخصيصاً.",
            // Governance
            "gov_vm_workspace_not_ready" to "مساحة العمل لم تجهز بعد — تعذر تحديث الحوكمة.",
            "gov_vm_revoke_failed" to "تعذر إلغاء المنح #%1\$s: %2\$s",
            // Files
            "files_vm_rename_rebound" to "أُعيدت تسمية العنصر إلى %1\$s — وأُعيد ربط %2\$d مرجعاً مسجّلاً إلى المسار الجديد.",
            "files_vm_import_mixed" to "تم استيراد %1\$d ملفاً إلى مجلد uploads — تعذّر استيراد %2\$d: %3\$s",
            "files_vm_picker_unavailable" to "تعذر فتح منتقي الملفات على هذا الجهاز (لا يوجد تطبيق مستندات) — تعذّر اختيار ملفات للاستيراد.",
            // Projects
            "proj_vm_created_active" to "أُنشئ المشروع «%1\$s» وأصبح المشروع النشط.",
            "proj_vm_move_identity_preserved" to "نُقل المشروع بنجاح مع الحفاظ على هويته (%1\$d جلسة، %2\$d مستنداً، %3\$d مهمة، %4\$d مخرجاً — كلها مثبتة ومتحقق منها).",
            "proj_vm_import_counts" to "ملفات: %1\$d، جلسات: %2\$d، دورات: %3\$d، مستندات: %4\$d، مهام: %5\$d، مخرجات: %6\$d",
            // ProjectRuntimeService
            "proj_rt_delete_requires_trash" to "حذف المشروع يتطلب نقله إلى المهملات أولاً (الحالة الحالية %1\$s) — الإتلاف ليس أول إجراء.",
            // MoneyInput / FxRateInput
            "money_input_precision" to "دقة عشرية أكثر من %1\$d خانات — الميكرو (10^-6) هو أصغر وحدة",
            "fx_input_not_positive" to "المعدل يجب أن يكون موجباً تماماً — الصفر والسالب ليسا معدل تحويل",
            // SessionExportService
            "transfer_pkg_unsafe_attachment_path" to "مسار مرفق غير آمن في الحزمة («%1\$s») — رُفض الاستيراد بالكامل.",
            // Budget
            "budget_vm_config_created" to "أُنشئت سياسة محاسبية جديدة مع أول فترة.",
            "budget_vm_pricing_registered_sync_failed" to "سُجّل تسعير مُدخل يدوياً (USER_CONFIG) — لكن تعذّرت مزامنة فهرس الإصدارات؛ استخدم «إعادة مزامنة الفهرس» للتعافي",
            "budget_vm_pricing_warn_provider_unknown" to "؛ تحذير: المزوّد غير معروف في السجل",
            "budget_vm_fx_registered" to "سُجّلت قاعدة تحويل جديدة (%1\$s) — دليل مُسجّل تشغيلياً، غير مُتحقق منه بشكل مستقل.",
            "budget_vm_entitlement_registered" to "سُجّل الاستحقاق (%1\$s…) — حالة التحقق: غير معروف (إدخال تشغيلي، ليس دليلاً من المزود).",
            "budget_vm_invalid_currency" to "رمز عملة غير صالح — ثلاثة أحرف لاتينية (مثال: USD)"
        )
        previousLiterals.forEach { (key, literal) ->
            assertEquals(
                "'$key' AR face must stay byte-identical to the pre-wave literal",
                literal,
                ar(key)
            )
        }
    }

    // ------------------------------------------------------------------
    // 6 — the ENVELOPE channel (the Projects family + the parsers + the
    //     package reasons) resolves through the DISPLAY SEAM in the
    //     effective locale — the no-silent-Arabic-fallback proof for the
    //     String-carried channels
    // ------------------------------------------------------------------

    @Test
    fun `envelope-carried VM messages resolve through the display seam in each locale`() {
        val codec = com.example.domain.core.uitext.ServiceMessageCodec
        // One envelope per String-carried family, exactly as the VMs build them.
        val envelopes = listOf(
            codec.encode("proj_vm_created_active", listOf("Demo")),
            codec.encode("proj_vm_move_identity_preserved", listOf(3, 5, 2, 1)),
            codec.encode("proj_rt_duplicate_name"),
            codec.encode("money_input_precision", listOf(6)),
            codec.encode("fx_input_not_positive"),
            codec.encode("transfer_pkg_missing_title"),
            // The composed import report shape: service envelope + counts
            // envelope embedded in one String.
            codec.encode("transfer_project_not_found") + " " +
                codec.encode("proj_vm_import_counts", listOf(1, 2, 3, 4, 5, 6))
        )
        envelopes.forEach { envelope ->
            val english = com.example.presentation.ui.format.uiStringDecoded(enContext, envelope)
            val arabic = com.example.presentation.ui.format.uiStringDecoded(arContext, envelope)
            assertTrue(
                "the EN resolution must not leak Arabic script (got '$english')",
                !Regex("[\\u0600-\\u06FF]").containsMatchIn(english)
            )
            assertTrue(
                "the AR resolution must stay Arabic (got '${arabic.take(30)}…')",
                Regex("[\\u0600-\\u06FF]").containsMatchIn(arabic)
            )
            assertNotEquals("the two locales must resolve differently", english, arabic)
        }
    }
}
