# agent-sandbox — تقرير الحالة (AI-V0-SEC-SBX-02)

**خط الأساس:** `fix/agent-sandbox-2@a942aa6` (فوق `main`)، والتقرير المفصّل للاستكمال: [`AGENT-SANDBOX-COMPLETION.md`](AGENT-SANDBOX-COMPLETION.md).

**الحالة (2027-01-01):** المسار A مُستكمل في الكود والاختبارات المحلية؛ تحقّق cgroup والاختبار الحي وCI وinstrumentation **NOT VERIFIED** (بيئة التنفيذ بلا cgroup مفوَّض ولا محاكي، ولم يُرفع الالتزام). المسار B: **NOT ADOPTED** بقرار موثّق، وPoC مكتوب ومُترجَم و**NOT VERIFIED**. لا يوجد أي fallback غير معزول.

## المسار A (ملخّص)

| البند | الحالة | ما نُفِّذ | الإثبات |
|---|---|---|---|
| A1 الثقة | PASS (TLS: NOT VERIFIED على جهاز) | اعتماد مثبّت، فحص من التطبيق، بصمة سياسة يُعيد حسابها العميل، تثبيت شهادة SPKI | `SandboxSecurityTest`، `SandboxPolicyUnitTest` |
| A2 النقل | PASS | قائمة صريحة، مسارات آمنة (لا روابط ولا hard links ولا ملتبسات)، deny-list + فحص المحتوى، سقفان في الطرفين، manifest بـ SHA-256 | `SandboxSecurityTest`، `test_server.py` |
| A3 المخرجات | PASS | حجر، تحقق، موافقة بـ diff، تطبيق ذرّي، تراجع متحقَّق | `SandboxLifecycleAndStagingTest` |
| A4 الموارد | PARTIAL | rlimits + tmpfs + seccomp + cgroup v2؛ رفض التشغيل عند غياب حد مطلوب | `test_server.py` (24/26؛ اختبارا cgroup SKIPPED محلياً) |
| A5 دورة الحياة | PASS | حالة صريحة، `run_id` إلزامي لمرة واحدة، استئناف بلا إعادة إرسال، إلغاء مؤكَّد | كلاهما |
| A6 الموافقة | PASS | نطاق كامل (11 حقلاً)، استهلاك CAS، انتظار داخل التنفيذ بلا إعادة دور النموذج | `SandboxAgentLoopTest`، `SandboxSecurityTest`، `Migration30to31Test` |
| A7 التدقيق | PASS | معرّفات وبصمات فقط؛ لا أوامر ولا محتوى ولا رمز | canary في الطرفين |
| A8 البروتوكول | PASS | الإشعارات لا تُنفَّذ؛ الرمز لا يُسجَّل | `McpSessionTest`، `test_server.py` |
| A9 الأدوات | PASS | المشغّل يعلن ما يشغّله فعلاً | `test_server.py` |

## المسار B — NOT ADOPTED

الخيارات المفتوحة (PRoot، abwrap-android، WAMR/wasm3، UserLAnd، Termux) لا توفّر بلا root منعاً للشبكة ولا حدود موارد لشجرة عمليات؛ `isolatedProcess` يغطي UID وبيانات التطبيق فقط. القرار والجدول في §5 من تقرير الاستكمال. PoC القياس: `app/src/androidTest/.../IsolatedProcessSandboxTest.kt` (مُترجَم، NOT VERIFIED).

## الأدلة المحلية

| الفحص | النتيجة |
|---|---|
| `python3 -m unittest -v test_server` (bubblewrap 0.13.1 فعلي) | 26: 24 ناجح، 2 SKIPPED (cgroup)، 0 فاشل |
| Kotlin: `com.example.application.governed.Sandbox*` | 68: 67 ناجح، 1 SKIPPED (الاختبار الحي)، 0 فاشل |
| Kotlin: الوحدة كاملة، APK، AAB، lint، instrumentation | انظر §4 في `AGENT-SANDBOX-COMPLETION.md` |
| CI | `.github/workflows/sandbox-runner.yml` مضاف؛ **NOT VERIFIED** (لم يُرفع) |

## ديون مؤجلة

| P | البند |
|---|---|
| P1 | تشغيل CI على الالتزام النهائي (cgroup + الاختبار الحي) |
| P1 | شارة نوع المشغّل داخل Studio وإلغاء لكل تشغيل في البطاقة |
| P1 | اختبار تثبيت شهادة TLS مقابل مشغّل HTTPS حقيقي |
| P1 | تنفيذ instrumentation وPoC المسار B على محاكي/جهاز |
| P2 | ديون سابقة خارج النطاق: `EXECUTE_SKILL`/`USE_INTEGRATION` في محرك القرار، تصنيف مهارة `scaffold`، تفويض principal |
