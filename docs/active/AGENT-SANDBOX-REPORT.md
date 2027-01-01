# agent-sandbox — تقرير الحالة (AI-V0-SEC-SBX-02)

**خط الأساس الحالي:** `fix/agent-sandbox-2@77ee49e` (رأس الفرع البعيد، PR #17)؛ باتش المعالجة التزام واحد فوقه. **التقرير المفصّل:** [`AGENT-SANDBOX-COMPLETION.md`](AGENT-SANDBOX-COMPLETION.md) (§8 و§9).

**الحالة (2027-01-02):** كود المسار A مُستكمل ومنفَّذ فيه المعالجة الإلزامية (cgroup fail-closed، دليل كل تشغيل، جداول seccomp لكل معمارية، فحوص صلاحيات مستقلة، بطاقة تشغيل مربوطة بحالة وقت التشغيل). **ما لم يُثبَت بعد:** فرض حدود cgroup على نواة مُفوِّضة، المشغّل الحي مع TLS/SPKI، وPoC المسار B على المحاكي (آخر تشغيل CI فاشل في 5 اختبارات؛ النسخة المصلحة لم تُشغَّل). سير العمل الجديد للـ CI موجود في الباتش فقط (تطبيق GitHub بلا صلاحية `workflows`)، ونسخة `test_server.py` على الفرع البعيد تالفة بالنقل (الباتش يصلحها). المسار B: **NOT ADOPTED**. لا fallback غير معزول.

**الحكم على الإغلاق:** REJECTED لنقص الإثبات (لا لخلل معروف في الكود). يرتفع بتطبيق الباتش وتشغيل CI على الالتزام الناتج.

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
| `python3 -m unittest -v test_server` (bubblewrap 0.13.1 فعلي، نواة 5.10) | 55: 51 ناجح، 4 SKIPPED (cgroup v2 غير مُفوَّض)، 0 فاشل (`logs/py-r8.log`) |
| Kotlin: `Sandbox*` + `ExtensionsViewModelTest` | 97: 90 ناجح، 7 SKIPPED (الاختبار الحي)، 0 فاشل (`logs/test-ui-15.log`) |
| Kotlin: الوحدة الكاملة | 2221: 2220 ناجح، 1 فاشل (اختبار حوكمة بتوقيت تحت الحمل، ينجح وحده)، 7 SKIPPED (`logs/test-full-final2.log`) |
| instrumentation (ترجمة) | `compileDebugAndroidTestKotlin` ناجح |
| CI (`build`) | **PASS** على رأس الفرع `77ee49e` (`actions/runs/53172142849`) |
| CI (`Instrumentation E2E on Emulator`) | **FAIL**: 5 اختبارات PoC بـ `DeadObjectException` عند الوصول (`actions/runs/53172142858`) |
| CI (وظائف المشغّل، التعريف القديم) | Python: «نجاح» **زائف** (الملف المرفوع لم يُستورد)؛ العميل الحي: المشغّل يرفض البدء بلا cgroup مُفوَّض. التعريف الجديد **NOT VERIFIED** (رفعه مرفوض بلا صلاحية `workflows`) |

## ديون مؤجلة

| P | البند |
|---|---|
| P0 | منح تطبيق GitHub صلاحية `workflows` (أو أن يطبّق المالك الباتش) ثم تشغيل سير العمل الجديد: cgroup v2 + المشغّل الحي + TLS على `ubuntu-latest` |
| P1 | رفع `tools/sandbox-runner/test_server.py` المصحَّح إلى الفرع (النسخة على الفرع `77ee49e` لا تُستورد؛ النسخة في الباتش سليمة) — المحاولتان انتظرتا تأكيد المستخدم وانتهت المهلة |
| P1 | عيب المحاكي: العملية المعزولة ميتة عند أول اتصال في 5 اختبارات PoC — يحتاج `logcat`/سبب القتل من جهاز أو محاكي محلي |
| P1 | شارة نوع المشغّل داخل Studio خارج الطرفية (شارة الاستوديو الحالية تعرض حالة الثقة فقط) |
| P2 | ديون سابقة خارج النطاق: `EXECUTE_SKILL`/`USE_INTEGRATION` في محرك القرار، تصنيف مهارة `scaffold`، تفويض principal |
