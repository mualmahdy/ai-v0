# agent-sandbox — تقرير الاستكمال (AI-V0-SEC-SBX-02)

**خط الأساس الأول:** `fix/agent-sandbox-2@a942aa6680efc0461b1d9ae04296472a617a4999` (بلا تغيير على `main`). **خط الأساس الحالي للباتش (§9):** `77ee49e99e7268aa00bcff1ff7a449d60d1ec757` (رأس الفرع البعيد).
**الالتزام النهائي:** `الالتزام الوحيد فوق خط الأساس (بصمته في ملف `.sha256` المرفق مع الباتش؛ التقرير لا يستطيع أن يحمل بصمة الالتزام الذي يحتويه)` — باتش واحد ``ai-v0-fix-agent-sandbox-completion.patch`` ببصمة SHA-256 `في `ai-v0-fix-agent-sandbox-completion.patch.sha256` المرفق`.
**تاريخ التحقق:** 2027-01-01 (الاستكمال)، 2027-01-02 (المعالجة، §8 و§9). بيئة التحقق: حاوية Linux (نواة 5.10) بلا cgroup v2 مفوَّض وبلا محاكي أندرويد؛ التفاصيل في §4.

**تحديث المعالجة (2027-01-02):** أُضيفت §8 «سجل المعالجة الإلزامية» بنتيجة لكل متطلب (ملفات، اختبارات، الأمر، النتيجة الفعلية، البيئة، الدليل، الحالة). الحالة الإجمالية بعد المعالجة: **PARTIALLY ACCEPTED** — إصلاحات P0/P1 منفَّذة ومُختَبَرة محلياً، وثلاثة بنود تبقى **NOT VERIFIED** في بيئتها الحقيقية (حدود cgroup على نواة تفويضية، الاختبار الحي مع TLS في CI، PoC المسار B على المحاكي) لسببين خارج الكود: صلاحية `workflows` غير ممنوحة لتطبيق GitHub (تعذّر رفع ملف سير العمل)، وسلوك المحاكي يقتل العملية المعزولة فور وصلها.

**الحالة الإجمالية (قبل المعالجة):** المسار A مُستكمل على مستوى الكود والاختبارات المحلية؛ وبنودٌ فيها **PARTIAL** أو **NOT VERIFIED** مذكورة بالاسم في §2 و§6 ولم تُحوَّل إلى نجاح. المسار B: **قرار بعدم الاعتماد** (§5) مع PoC مكتوب ومُترجَم لكن **NOT VERIFIED** (لا جهاز ولا محاكي في بيئة التنفيذ).

كل «PASS» أدناه مسنود إلى اختبار أو أمر قابل للإعادة مذكور في العمود نفسه. «NOT VERIFIED» = لم يُنفَّذ في بيئة تملك متطلباته. «NOT IMPLEMENTED» = غير موجود.

---

## 1. العيوب المكتشفة، سببها الجذري، الإصلاح، والاختبار

| # | العيب (على خط الأساس) | السبب الجذري | الإصلاح | الاختبار الدالّ |
|---|---|---|---|---|
| D1 | عزل المشغّل وهويته **مُعلَنان** منه فقط؛ لا تحقق مستقل | كان `describe` وحده يكفي لاعتبار الخادم مشغّلاً | `SandboxRunnerTrust`: اعتماد مثبّت محلي (العنوان، الهوية، الإصدار، البروتوكول، الخلفية، بصمة السياسة، بصمة الفحص، تثبيت شهادة TLS)، فحص من التطبيق قبل كل تشغيل (`aiv0/runner.probe`)، وإعادة حساب بصمة السياسة من وثيقتها الكاملة | `an ordinary MCP server offering run_command never passes…`، `a runner that only describes itself is not trusted…`، `changed endpoint, identity… blocks execution`، `…policy digest does not match…`، `…must present the same certificate` |
| D2 | ذاكرة الشجرة/عدد العمليات/القرص «مراقبة بالعينات» وتُوصف بأنها مفروضة | لا cgroups ولا tmpfs محدد في المشغّل القديم | المشغّل 3.0: cgroup v2 (`memory.max`, `pids.max`, `cpu.max`)، tmpfs بحجم ثابت لمساحة العمل و`/tmp`، rlimits لكل عملية، ورفض التشغيل (`-32001`) عند غياب أي حد مطلوب؛ لا يبدأ المشغّل إن فشل فحصه الذاتي | `test_a_run_whose_required_limit_is_unenforced_is_refused…`، `test_tree_memory_limit…`/`test_process_count_limit…` (cgroup؛ **SKIPPED** محلياً)، `a runner that cannot enforce a required limit…` |
| D3 | الموافقة مربوطة بالمحتوى فقط؛ بلا `toolCallId`/`runId`/principal/workspace/project | نموذج الموافقة السابق لا يحمل هذه الحقول | `SandboxApprovalScope` بـ 11 حقلاً؛ أعمدة Room v31؛ استهلاك CAS (`markTokenConsumed`)؛ مقارنة كل حقل عند الاستهلاك؛ تدقيق كل حالة | `an approval cannot move to another workspace, project, principal or tool`، `concurrent consumption… exactly once` (ثلاثة مخازن)، `Migration30to31Test` |
| D4 | «إعادة المحاولة» تعيد دور النموذج كله (موافقات متعددة لمهمة واحدة) | الموافقة كانت تُطلب خارج دورة تنفيذ الأداة | `ApprovalWaitContext`: الأداة تنتظر القرار داخل تنفيذها (`awaitDecision`) ثم تستهلك الرمز نفسه؛ أحداث `HUMAN_APPROVAL_WAITING/RESOLVED` غير قاتلة؛ إلغاء التنفيذ يلغي الطلب المعلّق | `a governed tool call waits for the decision…without replaying the model`، `rejecting while the call waits…`، `…expires while the call waits…`، `cancelling the execution while it waits…`، `SandboxAgentLoopTest` |
| D5 | سياسة النقل: روابط hard غير قابلة للكشف، محارف ملتبسة، مدخلات فارغة تُهمَل بصمت، أسماء حساسة فائتة | القراءة عبر API عام لا يكشف `nlink`؛ المطابقة على الاسم الخام فقط | `openRegularFile` (lstat لكل مقطع + `O_NOFOLLOW` + `fstat` + `nlink`)، مطابقة NFKC + lowercase، رفض المدخلات الفارغة/غير النصية، إضافة `googleservice-info.plist` و`id_ecdsa_dev` ونمط كلمات مرور بفراغات | `sensitive files are refused before consent…` (76 مساراً)، `unicode path tricks…`، `secret-looking content, traversal, binaries, links…`، `every env variant and credential shape…` |
| D6 | تطبيق المخرجات: تراجع غير متحقَّق، وقد يُعلَم نجاحاً بعد فشل استعادة | لم يكن هناك `RestoreState` ولا تحقق بعد الاستعادة | `SandboxOutputStaging.apply`: كتابة ذرّية لكل ملف، عند الفشل استعادة واحدة متحقَّقة لكل خطوة، النتيجة `Restored/Partial/NotNeeded`، و`Partial` يُبلَّغ به فشلاً | `a write failure rolls the earlier files back and verifies every restore`، `a restore that fails is reported as a partial restore…`، `a failed delete during rollback…`، `a hard-linked destination is never replaced` |
| D7 | دورة التشغيل: إعادة إرسال عند انقطاع، `run_id` اختياري، إلغاء غير مؤكد | لا حالة صريحة ولا معرّف تشغيل إلزامي | حالة `RunState` بانتقالات مُختبَرة، `run_id` إلزامي ويُقبل مرة واحدة (`-32000`)، `aiv0/run.status` للاستئناف دون إعادة إرسال، `DELETE` لا يُجيب 200 إلا بعد موت شجرة العمليات | `legal state transitions only`، `a dropped connection resumes…never re-sends`، `…never started ends FAILED and is not re-sent`، `cancel…announces CANCELLED only after the runner confirmed…`، `test_closing_the_session_cancels_and_waits…` |
| D8 | أدوات MCP عامة من صنف التنفيذ تسجَّل وتُستدعى دون المرور بالقبول | التسجيل العام يقبل كل أداة | `ExtensionManager.isExecutionClassTool` (اسم + وصف) يمنع التسجيل ويعرض المحظور في `blockedExecutionTools` | `execution-class MCP tools are recognised under any name` |
| D9 | ملفات التشغيل السابق تبقى مرئية للتشغيل التالي في الجلسة نفسها | مجلد عمل لكل جلسة | مساحة tmpfs لكل تشغيل تُمحى بعده | `test_files_are_per_run_and_never_leak_into_the_next_run_of_the_same_session`، `test_two_concurrent_runs_on_one_runner_are_independent`، `a typed command…every run carries exactly its own files` |
| D10 | لا مانع لنواة للانفصال عن namespaces أو رفع الصلاحيات داخل الصندوق | لم يكن هناك seccomp | seccomp (BPF كلاسيكي): `unshare/setns/mount/pivot_root/keyctl/ptrace/bpf/userfaultfd/…` → `EPERM`، `clone3/io_uring_*` → `ENOSYS`، `clone` بأعلام namespaces → `EPERM`؛ `--cap-drop ALL` + `no_new_privs` | `test_sandboxed_code_cannot_create_namespaces_mount_or_use_keyctl_but_can_fork`، `test_every_run_inherits_the_kernel_rlimits_and_the_hardened_process_flags` |
| D11 | `/proc` المضيف مرئي | لم يكن `/proc` خاصاً بالتشغيل | PID namespace + `--proc /proc`؛ فحص ذاتي عند البدء يرفض الإقلاع إن لم يُفرض `host_proc` | `test_environment_host_files_and_network_are_hidden`؛ محلياً: المشغّل يرفض البدء في هذه الحاوية (سلوك صحيح، موثّق في §4) |

---

## 2. حالة بنود العقد بنداً بنداً

| البند | الحالة | الدليل / الملاحظة |
|---|---|---|
| **A1** هوية المشغّل وثقته | **PASS** | D1. زر «اعتماد كمشغّل معزول» يعرض ما فحصه التطبيق بنفسه مقابل ما يعلنه المشغّل (`RunnerTrustDialog`). تثبيت شهادة TLS (SPKI) لـ HTTPS مُنفَّذ؛ لم يُختَبَر مقابل مشغّل TLS حقيقي على جهاز → ذلك المسار **NOT VERIFIED**. |
| **A2** نقل الملفات | **PASS** | D5. قائمة صريحة، رفض `..`/مطلق/ملتبس/روابط، deny-list + فحص المحتوى، سقف العدد (100) والحجم (1MB/ملف، 4MB/إجمالي) في العميل والخادم، manifest بـ SHA-256 وبصمة قائمة، والموافقة تعرض الوجهة والمشغّل والملفات ببصماتها والحدود والشيفرة. `gradle.properties` ومثله **مرفوضة دائماً** (أشد من العقد: لا مسار «موافقة استثنائية» كي لا يوجد استثناء يُوافق عليه تلقائياً). |
| **A3** استرجاع المخرجات | **PASS** | D6. حجر، تحقق مسار/نوع/حجم/حساسية، موافقة مستقلة تعرض diff، تطبيق ذرّي، تراجع متحقَّق، لا حذف، لا كتابة خارج المشروع. |
| **A4** حدود الموارد والشبكة | **PARTIAL** | الآليات منفَّذة بالكامل (D2, D10, D11) ومُختَبَرة على نواة حقيقية محلياً **عدا** اختباري cgroup (`memory.max`, `pids.max`) لأن الحاوية لا تملك تفويض cgroup v2 → **SKIPPED** محلياً (لا PASS). سقف المعالج `cpu.max` مُنفَّذ ومُدرَج في البصمة، واختباره المباشر غير موجود. CI workflow أُضيف لتشغيلها على GitHub (`sandbox-runner.yml`) لكنه **NOT VERIFIED** (لم يُرفع). |
| **A5** دورة الحياة وIdempotency | **PASS** | D7. `events()` مراقبة فقط؛ `collecting events twice runs once`. |
| **A6** ربط الموافقة | **PASS** | D3, D4. الانتظار داخل التنفيذ هو المسار الأساسي؛ مسار «الإيقاف ثم إعادة المحاولة» بقي للمستدعين بلا سياق انتظار (`a direct caller without the waiting context pauses…`) وهناك لا تعبر الموافقة إلى تنفيذ آخر. |
| **A7** التدقيق وحماية الأسرار | **PASS** | `test_audit_holds_no_command_content_file_names_or_token`، `the approval lifecycle is audited`، `…audit lines carry no code`. سجل المشغّل ملفٌ يكتبه المشغّل خارج الصندوق، بدوران عند 5MB. |
| **A8** صحة بروتوكول MCP | **PASS** | `test_notifications_are_never_executed_or_listed_as_tools`، `test_wrong_token_is_rejected`، `McpSessionTest` (القائمة الكاملة في `:app:testDebugUnitTest`). |
| **A9** وضوح دعم الأدوات | **PASS** | المشغّل يعلن `toolchains` بإصداراتها؛ `requireToolchain` يرفض ما لا يعلنه؛ `run_tests` = Python `unittest` فقط ومُعلَن كذلك. |
| **B1–B5** Android Local Sandbox | **قرار: NOT ADOPTED** · PoC **NOT VERIFIED** | §5. لا يوجد Local Sandbox في التطبيق ولا ادعاء بوجوده؛ لا fallback غير معزول. |
| **§6** التكامل (لا مسار يتجاوز الصندوق) | **PASS** | قائمة مواقع الاستدعاء في §3. |
| **§7** الواجهة | **PARTIAL** | بطاقة الموافقة في Studio تعرض الوجهة وهوية المشغّل وخلفيته ونتيجة فحص التطبيق وآليات الفرْض والحدود والملفات ببصماتها والشيفرة، وزر «السماح دائماً» مخفٍّ لأدوات الصندوق؛ الطرفية (شاشة الإضافات) فيها إلغاء فعلي بحالة؛ مربع الاعتماد يفرّق «مُتحقَّق» عن «مُعلَن». **NOT IMPLEMENTED:** شارة نوع المشغّل (محلي/بعيد/غير متاح) داخل Studio نفسه، وزر إلغاء لكل تشغيل داخل البطاقة (إلغاء دور المحادثة يلغي التشغيل عبر `awaitRun`)، ومراجعة diff كواجهة مستقلة ( Diff موجود داخل نص موافقة التطبيق). لم تُختَبَر تخطيطات RTL/الشاشات الصغيرة لتغييرات هذه المهمة (لا محاكي). |
| **§11.1** Kotlin | **PASS** (unit) · **NOT VERIFIED** (instrumentation) | `2203 اختباراً: 2202 ناجح، 0 فاشل، 1 SKIPPED (`SandboxRunnerLiveTest`) — `BUILD SUCCESSFUL` في 4م55ث (`logs/test-full-final.log`). خط الأساس قبل التغييرات: 2165 اختباراً.`؛ APK/AAB/lint: `debug APK (105,665,219 بايت) وrelease AAB غير موقّع (40,284,568 بايت) بُنيا بنجاح. lint: **11 خطأً، كلها سابقة على خط الأساس في ملفات لم تُعدَّل** (`FileTransferService.kt:203`، `SandboxProjectFileStore.kt:259`، `WorkspaceNavigationCoordinator.kt:214`، `AndroidManifest.xml:88`، `strings.xml:2`)، و0 جديدة (كان 12 قبل إصلاح `O_CLOEXEC` في `SandboxWorkspaceStorageAdapter`). لم تُستخدم خطة baseline لإخفائها.`؛ instrumentation: `مصدر instrumentation (منه PoC المسار B) **يُترجَم** (`compileDebugAndroidTestKotlin` ناجح)؛ **لم يُنفَّذ** — لا محاكي ولا جهاز.` |
| **§11.2** MCP والمشغّل | **PASS** محلياً · **NOT VERIFIED** في CI | `26 اختباراً على bubblewrap 0.13.1 حقيقي: 24 ناجح، 2 SKIPPED (cgroup v2 غير مفوَّض في الحاوية)، 0 فاشل — `OK (skipped=2)` في 6.0ث (`logs/py-unittest-final.log`).`؛ `SandboxRunnerLiveTest` (العميل الحقيقي ↔ المشغّل الحقيقي): **SKIPPED** محلياً لأن المشغّل يرفض التشغيل بلا cgroup (سلوك صحيح)؛ أُضيف job CI يفشل إن تُخُطِّي. |
| **§11.3** مصفوفة B5 على الأجهزة | **NOT VERIFIED** | لا جهاز ولا محاكي. |
| **§11.4** المحاكاة المحلية | **PARTIAL** | البنود 1،2،3،5،6،7: اختبارات Kotlin بسلك MCP وهمي (`SandboxFixture`). البند 4 (نجاح/فشل/مهلة/إلغاء/استنزاف): على المشغّل الحقيقي في `test_server.py`. سلسلة «العميل↔المشغّل» الكاملة: NOT VERIFIED محلياً (أعلاه). |
| **§12** بوابات القبول | انظر §6 | البنود غير المحقَّقة: PoC المحلي (القرار بعدم الاعتماد يحلّ محلّه صراحة)، CI، وتحقق cgroup. |

---

## 3. مسح مواقع التنفيذ (لا مسار يتجاوز القبول والصندوق)

| الموقع | ماذا يفعل | كيف يخضع للحوكمة |
|---|---|---|
| `GovernedCodingToolAdapter.execute` → `CodingToolchainService.executeTool` | `run_code`/`run_tests`/`run_terminal`/`apply_run_outputs` من الوكيل | `AdmissionControlService` (10 مراحل): خطة النقل، الموافقة المربوطة بالنطاق، المشغّل الموثوق فقط. **الطريق الوحيد** لتنفيذ الشيفرة. |
| `SandboxTerminalService.execute` → `executeTool` | الأوامر المكتوبة في الطرفية | القبول نفسه؛ لا مسار أقل حوكمة. |
| `ExecutionService` (حلقة الأدوات) | يستدعي `SelfAdmittingTool` داخل `ApprovalWaitContext` | لا ينفّذ شيئاً بنفسه؛ يبث أحداث الانتظار/القرار. |
| `ExtensionManager` (أدوات MCP العامة) → `McpClient.callTool` | استدعاء أدوات خوادم MCP المضافة | أدوات صنف التنفيذ (اسم/وصف) **لا تُسجَّل**؛ الباقي استدعاء بعيد عند الخادم (لا ينفّذ على الجهاز). قاعدة استدلالية: خادم يصف أداة تنفيذية وصفاً مضللاً يمرّ — خطر متبقٍّ في §6. |
| `SkillRuntime` (المهارات) | محللات استدلالية داخل العملية (لا مفسر ولا `exec`) | لا تنفيذ شيفرة. |
| `Runtime.getRuntime()` في `SafeDiagnosticsTool`, `McpClient` | إحصاءات ذاكرة فقط | ليس تنفيذاً. |
| `ChatCapabilitiesViewModel.invokeTool` → `ExecutionService.executeStandaloneTool` → `handleToolExecution` | استدعاء أداة من قائمة القدرات في Studio | مسار القبول نفسه تماماً (`handleToolExecution`، مع `ExecutionScope`). |
| `DecisionActionType.EXECUTE_SKILL/USE_INTEGRATION` | أنماط قرار (تعداد) | لا تنفيذ مباشر مرتبط بها في هذه المسارات. |

---

## 4. التحقق المحلي (الأوامر والنتائج)

| # | الأمر | النتيجة |
|---|---|---|
| 1 | `PATH=<bwrap 0.13.1> python3 -m unittest -v test_server` (في `tools/sandbox-runner`) | 26 اختباراً على bubblewrap 0.13.1 حقيقي: 24 ناجح، 2 SKIPPED (cgroup v2 غير مفوَّض في الحاوية)، 0 فاشل — `OK (skipped=2)` في 6.0ث (`logs/py-unittest-final.log`). |
| 2 | `./gradlew :app:testDebugUnitTest --tests 'com.example.application.governed.Sandbox*'` | 68 اختباراً: 67 ناجح، 0 فاشل، 1 SKIPPED (`SandboxRunnerLiveTest`) |
| 3 | `./gradlew :app:testDebugUnitTest` (TZ=UTC، كامل الوحدة) | 2203 اختباراً: 2202 ناجح، 0 فاشل، 1 SKIPPED (`SandboxRunnerLiveTest`) — `BUILD SUCCESSFUL` في 4م55ث (`logs/test-full-final.log`). خط الأساس قبل التغييرات: 2165 اختباراً. |
| 4 | `./gradlew :app:lintDebug :app:assembleDebug :app:bundleRelease` | debug APK (105,665,219 بايت) وrelease AAB غير موقّع (40,284,568 بايت) بُنيا بنجاح. lint: **11 خطأً، كلها سابقة على خط الأساس في ملفات لم تُعدَّل** (`FileTransferService.kt:203`، `SandboxProjectFileStore.kt:259`، `WorkspaceNavigationCoordinator.kt:214`، `AndroidManifest.xml:88`، `strings.xml:2`)، و0 جديدة (كان 12 قبل إصلاح `O_CLOEXEC` في `SandboxWorkspaceStorageAdapter`). لم تُستخدم خطة baseline لإخفائها. |
| 5 | `./gradlew :app:compileDebugAndroidTestKotlin` | مصدر instrumentation (منه PoC المسار B) **يُترجَم** (`compileDebugAndroidTestKotlin` ناجح)؛ **لم يُنفَّذ** — لا محاكي ولا جهاز. |
| 6 | `python3 scripts/s2_runner_smoke.py` (محاكاة محلية للمشغّل الحقيقي بـ bwrap) | نُفِّذ عبر سلك MCP محلي: تشغيلان في الجلسة نفسها بلا تسريب ملفات (`NO-LEAK`)، تكرار `run_id` → `-32000`، حد غير مفروض → `-32001 processes` (صادق: لا cgroup هنا)، `run_id` ناقص → `-32602`، مهلة → `TIMED_OUT`، ذاكرة 600MB → `MemoryError`، قرص/ملف → `File size limit exceeded`، `unshare` → `Operation not permitted`، إلغاء بـ `DELETE` → 200 بعد 0.02ث مع `CANCELLED` ولا عملية باقية، وسجل تدقيق بلا نص الأمر (`logs/smoke-final.log`). الفحص الذاتي للمشغّل في هذه الحاوية يُظهر `host_proc` غير مفروض فيرفض الإقلاع بالإنتاج — سلوك صحيح. |

**قيود البيئة المعلنة:** (أ) الحاوية تُقنّع أبنية `/proc` فلا يمكن تركيب `/proc` خاص؛ لذلك يرفض `server.py` البدء هنا لأنه يرى `host_proc` غير مفروض — وهذا هو السلوك المطلوب، ولا يُعدَّل للبيئة. الاختبارات الوحدوية للمشغّل تستخدم حلاًّ **للاختبار فقط** (`--ro-bind /proc /proc` وإسقاط `--disable-userns`) موثّقاً في `test_server.py` ولا يمسّ إنتاج `server.py`. (ب) لا تفويض cgroup v2: اختبارات cgroup تُتخطّى صراحةً، والمشغّل يرفض أي تشغيل يتطلب `tree_memory/processes` — لا تُوصف هذه الحدود بأنها «مفروضة» هنا. (ج) لا KVM ولا محاكي ولا جهاز: instrumentation وPoC المسار B غير منفَّذة. (د) `Phase3FormatTest` (3 اختبارات) تفشل في هذه الحاوية إن لم يُضبط `TZ=UTC` (البيئة الحاوية HKT) وتنجح معه؛ ليست مرتبطة بهذه المهمة.

---

## 5. المسار B — Android Local Sandbox: الفحص والقرار

### 5.1 جدول الفحص (بيانات المستودعات كما فُحصت في 2027-01-01)

| المشروع | آخر إصدار/نشاط | الترخيص | الآلية | ما لا يوفره | الحكم |
|---|---|---|---|---|---|
| Termux `terminal-view`/`terminal-emulator` | تطبيق Termux 0.118.3 (2025-05-22)؛ artefact على Maven منذ 2021 (0.106.x) | التطبيق GPL-3.0 (المشروع يوضح أن مكتبتي الطرفية Apache-2.0) | محاكي طرفية (عرض) | أي عزل: ليست صندوقاً | لا يُستخدم: لا يضيف عزلاً، والتطبيق نفسه GPL |
| PRoot (`termux/proot`) | نشط (آخر التزام 2026-12-30) | GPL | `ptrace` ومحاكاة مسارات في user-space | UID مستقل، عزل شبكة، cgroups، حماية من بيانات التطبيق (يعمل بUID التطبيق نفسه) | لا يُعتمد كحد أمني |
| abwrap-android | نشط (آخر التزام 2026-12-28، 16 التزاماً، بلا إصدار) | MIT | seccomp-BPF + `SECCOMP_RET_TRACE`/ptrace لملفات فقط | بالنص: «لا يعزل PID/IPC/UTS/الشبكة، ولا cgroups، ولا Binder»؛ الشبكة تبقى أصلية | يفشل بوابات B3/B4 (شبكة، موارد) |
| WAMR | WAMR-2.4.6 (2026-11-17) | Apache-2.0 (+ استثناء LLVM) | مفسر WASM داخل العملية | ليس بديلاً عن Bash/Gradle؛ سقف ذاكرة الخط ممكن، وسقف CPU غير مذكور | مسار ضيق محتمل لمهام «حساب فقط»؛ لا يلبي تشغيل Python/الأدوات الحقيقية في نطاق هذه المهمة |
| wasm3 | v0.9.1-beta.1 (2026-09-10)؛ «مرحلة صيانة دنيا» | MIT | مفسر WASM مع Gas metering | كالسابق | كالسابق |
| UserLAnd | المستودع أصبح لالتقاط الأخطاء فقط (2026-11-18) | غير مذكور في الصفحة | PRoot | كـ PRoot | مرجع فقط |
| Andronix | — | التطبيق مغلق المصدر | PRoot + rootfs | كـ PRoot | لا يُستخدم |

لم يُنسخ أي كود من هذه المشاريع؛ لا إشعارات تراخيص جديدة.

### 5.2 القرار التقني

**لا يُعتمد Local Sandbox.** السبب ليس نقص التجربة بل غياب الآلية: على أندرويد بلا root لا توجد طريقة مفروضة بالنواة لمنع الشبكة عن عملية، ولا لتحديد ذاكرة/معالج/عدد عمليات شجرة كاملة (لا تفويض cgroups)، ولا لإخفاء PID المضيف. الأدوات المتاحة (PRoot، abwrap) تنصّ هي نفسها على أنها لا توفر ذلك. الخيار الوحيد الذي توفره المنصة هو `isolatedProcess` (UID بلا صلاحيات، بلا بيانات التطبيق، وبلا مجموعة `inet`)، وهو يغطي بوابتين من بوابات B5 (UID منفصل، منع بيانات التطبيق، وغالباً منع الشبكة عبر UID) ولا يغطي بوابة الموارد ولا إيقاف شجرة العمليات كوحدة. لذلك:

- المهام الحساسة تبقى على المشغّل الخارجي الموثوق أو تُرفض؛ **لا fallback** محلي غير معزول.
- لا تُستخدم كلمة «معزول» عن أي مسار محلي في الواجهة.

### 5.3 PoC المكتوب (حالة: NOT VERIFIED)

`app/src/androidTest/java/com/example/sandbox/` يضم خدمة `IsolatedBrokerService` (مُعلَنة `isolatedProcess="true` في manifest الاختبار فقط، ولا تدخل APK الإنتاج) و`IsolatedProcessSandboxTest` الذي يقيس على الجهاز: B1 اختلاف UID، B2 منع قراءة/سرد بيانات التطبيق وقاعدة البيانات، B3 رفض مقبس إنترنت، B5 الوصول لملف فقط عبر واصف ممنوح عبر Binder، B6 رفض `chown` إلى root. المصدر **يُترجَم** (`compileDebugAndroidTestKotlin`)؛ **لم يُنفَّذ** لغياب المحاكي/الجهاز. بنود B5 رقم 5،6،7،8،9،10،12 (traversal، تشغيل shell وابنه، إيقاف السلالة، مهلة، سقوف الموارد، DNS/UDP، مصفوفة API/أجهزة) **غير منفَّذة**.

---

## 6. المخاطر المتبقية والديون

| P | البند | الأثر الأمني |
|---|---|---|
| P1 | تحقق cgroup (`memory.max`/`pids.max`) و`SandboxRunnerLiveTest` لم يُنفَّذا محلياً؛ CI workflow جديد لم يُشغَّل بعد | الحدود مُنفَّذة في الكود ومُختَبَرة جزئياً؛ الإثبات الكامل معلّق على CI |
| P1 | شارة نوع المشغّل داخل Studio وإلغاء لكل تشغيل داخل البطاقة (§7) | وظيفية/وضوح؛ لا تضعف الحدود |
| P1 | مسار HTTPS: تثبيت شهادة SPKI مُنفَّذ بلا اختبار مقابل مشغّل TLS حقيقي | ثقة القناة غير مثبتة عملياً |
| P1 | اختبارات instrumentation (منها PoC المسار B) لم تُنفَّذ | B5: NOT VERIFIED |
| P2 | أدوات MCP العامة تُصفَّر بقالب استدلالي (اسم/وصف) | خادم يصف أداة تنفيذية وصفاً مضللاً يمرّ (التنفيذ عنده هو، لا على الجهاز) |
| P2 | بصمة الربط (legacy) في الذاكرة لل أدوات غير المرتبطة | الموافقات المرتبطة بالصندوق محفوظة في Room (v31) |
| — | ديون سابقة على الفرع خارج نطاق هذه المهمة ولم تُعالَج: `EXECUTE_SKILL` في محرك القرار لا يمرّ بالقبول (لا ينفّذ شيئاً اليوم)، مهارة `scaffold` مصنّفة READ_ONLY، `USE_INTEGRATION` بلا حد تفويض، وتفويض principal لا يعمل في الإنتاج | موثّقة هنا كي لا تُقرأ كأنها محلولة |

---

## 7. التسليم

- **باتش واحد:** ``ai-v0-fix-agent-sandbox-completion.patch`` — `git format-patch` على الالتزام `الالتزام الوحيد فوق خط الأساس (بصمته في ملف `.sha256` المرفق مع الباتش؛ التقرير لا يستطيع أن يحمل بصمة الالتزام الذي يحتويه)` فوق `a942aa6680efc0461b1d9ae04296472a617a4999`.
- **SHA-256:** `في `ai-v0-fix-agent-sandbox-completion.patch.sha256` المرفق`.
- **التطبيق:** `git clone <repo> && git checkout fix/agent-sandbox-2 && git am ai-v0-fix-agent-sandbox-completion.patch` (أو `git apply`). تم التحقق على نسخة نظيفة من خط الأساس: نسخة نظيفة من `a942aa6` قبل التطبيق، ثم `git am`، ثم مطابقة شجرة الملفات بالكامل مع شجرة العمل النهائية (`git diff --stat` فارغ).
- **قائمة الملفات:** انظر `git show --stat` على الالتزام (59 ملفاً: 48 معدَّلاً، 11 مضافة، منها `app/schemas/…/31.json` و`.github/workflows/sandbox-runner.yml` و`docs/active/AGENT-SANDBOX-COMPLETION.md`).
- **CI:** `.github/workflows/sandbox-runner.yml` مضاف (اختبارات Python على bwrap+cgroup حقيقيين، والاختبار الحي). روابط تشغيل: **لا يوجد** — لم يُرفع الالتزام (يتطلب موافقة المالك على الدفع).
- **Third-party notices:** لا تغيير؛ لا كود منسوخ.

---

## 8. سجل المعالجة الإلزامية — 2027-01-02 (الأمر: MANDATORY REMEDIATION ORDER)

**خط الأساس:** `fix/agent-sandbox-2@ff8a01a` (التزام المالك الذي طُبِّق عليه باتش الاستكمال؛ لم يُعدَّل `main` ولم يُحذف أي التزام). **التسليم:** باتش واحد `ai-v0-agent-sandbox-remediation.patch` فوق `ff8a01a` وبصمته في `ai-v0-agent-sandbox-remediation.patch.sha256`.
**بيئة التحقق المحلية:** حاوية Linux، نواة `5.10.134`، cgroup v1 على المضيف (لا تفويض cgroup v2 ممكن)، `/proc` مقنّع (مجموعة الاختبار تستبدل `--proc` بربط للقراءة فقط وتعلن ذلك)، bubblewrap 0.13.1 مبني محلياً، JDK 21، `TZ=UTC`، بلا محاكي/KVM. **بيئة CI:** GitHub-hosted `ubuntu-latest` (تعريف سير العمل القديم الموجود على الفرع).

الحالات: **VERIFIED** = نُفِّذ الاختبار المذكور ونجح في البيئة المذكورة. **PARTIAL** = نُفِّذ جزء من المتطلب ونُفِّذ اختباره، وجزء آخر لم يُختَبَر في بيئته. **NOT VERIFIED** = لم يُنفَّذ في بيئة تملك متطلباته. **FAILED** = نُفِّذ وفشل.

| المعرف | ملفات التنفيذ | الاختبارات | الأمر | النتيجة الفعلية | البيئة | الدليل | الحالة |
|---|---|---|---|---|---|---|---|
| **3.1** cgroup fail-closed: فشل إنشاء/ضبط cgroup يمنع بدء العملية | `tools/sandbox-runner/server.py`: `CgroupV2.prepare` (يكتب `memory.max`/`pids.max`/`cpu.max` ويقرأها مرة أخرى)، `RunCgroup.attach_self_and_verify` (يكتب `0` في `cgroup.procs` ويقارن `/proc/self/cgroup`)، `run_command` (يرفض قبل `Popen`) | `CgroupFailClosedTest.test_nothing_starts_when_the_run_cgroup_cannot_be_created`, `…_when_a_limit_cannot_be_written`, `…_when_a_limit_does_not_read_back`, `test_prepare_writes_and_reads_back_every_tree_limit`, `test_attach_refuses_a_process_that_is_not_in_the_run_cgroup`, `test_a_controller_missing_at_run_time_is_reported_as_unenforced_for_that_run` | `cd tools/sandbox-runner && TZ=UTC python3 -m unittest -v test_server` | 6/6 ناجحة؛ كل اختبار رفض يؤكد `popen.assert_not_called()` | محلية | `logs/py-r8.log` | **VERIFIED** (مسارات الرفض) |
| **3.1b** إنشاء cgroup على cgroupfs حقيقي وتنظيفه | كما أعلاه + `RunCgroup.destroy` | `RunnerTest.test_the_run_cgroup_is_removed_and_holds_no_process_after_a_cancel` | كما أعلاه | SKIPPED (`cgroup v2 delegation unavailable here`) | محلية | `logs/py-r8.log` | **NOT VERIFIED** |
| **3.2** سقف المعالج (`cpu.max` على الشجرة كلها، مقابل `RLIMIT_CPU` لكل عملية) | `server.py`: `enforcement_map` (`cpu` → `cgroup-v2:cpu.max`)، `enforcement_evidence` (مفتاحا `cpu` و`cpu_time_per_process` منفصلان)، `_cpu_within_quota` | `RunnerTest.test_cpu_quota_is_enforced_by_cpu_max_on_the_whole_process_tree` (أربع عمليات مشغولة لثانيتين، يقيس `cpuUsageUsec` مقابل الحصة) | كما أعلاه | SKIPPED (بلا تفويض) | محلية | `logs/py-r8.log` | **NOT VERIFIED** |
| **3.3** دليل كل تشغيل (requested / configured / verified / unavailable) | `server.py`: `enforcement_evidence`، نتيجة `run_command` تحمل `evidence` و`counters` و`leftoverProcesses` | `EnforcementEvidenceTest.test_a_plain_run_reports_what_was_verified_configured_and_unavailable`, `test_a_timed_out_run_proves_the_timeout_and_the_tree_death`, `test_a_cancel_racing_the_deadline_yields_exactly_one_outcome` | كما أعلاه | 3/3 ناجحة | محلية | `logs/py-r8.log` | **VERIFIED** |
| **3.3b** الدليل يصل إلى العميل والواجهة | `IsolatedExecutionRunnerPort.kt` (`LimitEvidence`, `RunnerStatus.evidence`), `McpSandboxRunnerAdapter.kt` (`evidenceOf`, `status()`), `SandboxRunCard.kt` | `SandboxRunCardTest.a completed run's status carries the runner identity and its per-limit evidence`, `the adapter parses the runner's evidence…` | `./gradlew :app:testDebugUnitTest --tests 'com.example.application.governed.Sandbox*'` | ناجحة | محلية | `logs/test-ui-15.log` | **VERIFIED** |
| **4.1** جداول seccomp لكل معمارية من مصدر النواة | `server.py`: `DENIED_SYSCALLS`/`ENOSYS_SYSCALLS`/`CLONE_SYSCALL`/`AUDIT_ARCH` لكل من `x86_64` و`aarch64`، `host_arch()`، `seccomp_program(arch)`؛ `tools/sandbox-runner/gen_syscalls.py` → `kernel/syscall_numbers.json` (الوسم `v6.6`، مسار وبصمة sha256 لكل مصدر) | `SeccompTableTest.test_tables_match_the_linux_kernel_sources`, `test_every_supported_architecture_denies_the_same_syscall_names`, `test_the_numbers_that_differ_between_architectures_are_not_shared`, `test_x86_64_filter_decides_on_x86_64_numbers`, `test_aarch64_filter_decides_on_aarch64_numbers`, `test_the_policy_digest_binds_the_architecture_and_its_numbers` | كما أعلاه | 6/6 ناجحة (مُفسِّر BPF كلاسيكي يقيّم كل رقم على معماريته) | محلية | `logs/py-r8.log` | **VERIFIED** (x86_64 تنفيذياً) · aarch64: مطابقة الأرقام والمرشّح مُثبتة، التنفيذ على نواة aarch64 **NOT VERIFIED** |
| **4.2** رفض المعماريات غير المدعومة بلا بديل أضعف | `server.py`: `seccomp_program` يرمي `ValueError`، `run_command` يرفض `unsupported-architecture` قبل `Popen`، `main()` يرفض البدء | `SeccompTableTest.test_unsupported_architectures_have_no_filter_and_no_fallback` (`popen.assert_not_called()`), `SelfTestIndependenceTest.test_an_unsupported_host_is_refused_before_any_check_runs` | كما أعلاه | 2/2 ناجحة | محلية | `logs/py-r8.log` | **VERIFIED** |
| **4.3** فشل تثبيت seccomp يرفض التشغيل؛ الحارس داخل الصندوق | `server.py`: `WRAPPER` (`AIV0-GATE:ok` / `AIV0-GATE-FAIL`)، `parse_gate`، `EXIT_GATE` | `EnforcementEvidenceTest.test_seccomp_installation_failure_refuses_the_run`, `test_the_gate_refuses_the_run_when_a_mechanism_is_missing`, `RunnerTest.test_sandboxed_code_cannot_create_namespaces_mount_or_use_keyctl_but_can_fork`, `test_every_denied_syscall_is_refused_by_the_filter_on_this_architecture` | كما أعلاه | 4/4 ناجحة (مرشّح غير صالح ⇒ `SANDBOX_FAILED: sandbox-gate:missing` ولا مخرجات) | محلية | `logs/py-r8.log` | **VERIFIED** |
| **5** استقلالية فحوص رفع الصلاحيات | `server.py`: `self_test_specs` (لكل فحص أمر وحُكمه)، `check_sandbox` يُعيد قاموساً `{اسم الفحص: السبب}`، `main()` يرفض البدء عند أي فحص فاشل | `SelfTestIndependenceTest.test_a_hidden_unshare_success_is_reported_even_though_mount_is_refused`, `test_a_hidden_mount_success_is_reported_on_its_own`, `test_a_broken_network_isolation_is_reported_on_its_own`, `test_a_failed_gate_fails_the_sandbox_check_and_nothing_is_assumed` | كما أعلاه | 4/4 ناجحة (كل فشل مُخفَّى يُبلَّغ باسمه وحده) | محلية | `logs/py-r8.log` | **VERIFIED** |
| **6** CI على Linux حقيقي (cgroup v2، seccomp، عزل، مهلة، إلغاء) | `.github/workflows/sandbox-runner.yml` (تفويض `chown -R` + `subtree_control`، إخفاق عند أي اختبار مُتخطّى، بصمات الملفات، 4 مشغّلات: عادي + 3 TLS) | `test_server.py` كامل + `SandboxRunnerLiveTest` | — | **لم يعمل تعريف السير العمل الجديد**: دفع `.github/workflows/` مرفوض بـ `403 Resource not accessible by integration` (تطبيق GitHub بلا صلاحية `workflows`). تحت التعريف القديم: وظيفة Python «نجحت» زائفاً في 16 ثانية (الملف المرفوع لم يُستورد أصلاً)، ووظيفة العميل فشلت لأن المشغّل يرفض البدء بلا cgroup مُفوَّض (`runner exited at startup`) | CI (`ubuntu-latest`) | `actions/runs/53172143039`، `53166383538` | **NOT VERIFIED** (متطلب أمني إلزامي لم يُثبَت في CI) |
| **7** تكامل المشغّل الحي (`SandboxRunnerLiveTest`) | `app/src/test/…/SandboxRunnerLiveTest.kt` (7 اختبارات: الهوية/السياسة، رفض مشغّل غير موثوق، تشغيل + حالة + مخرجات + دليل، إلغاء مؤكَّد، انقطاع واستئناف بلا إعادة إرسال، TLS بالبصمة الصحيحة/خاطئة/مفتاح آخر/CA غير موثوق، اعتماد يثبّت البصمة)، `TlsPinning.kt` (`RecordingTrustManager(trustStore)`), `SandboxFixture.kt` (اتصال قابل للحقن)، `McpSession.establish()`، `McpSandboxRunnerAdapter.cancel` (إلغاء مبكر عندما لم يُرسَل الأمر بعد) | `SandboxRunCardTest.a cancel before the runner session exists…`, `a lost connection and a runner refusal are reported with their cause…` | `./gradlew :app:testDebugUnitTest --tests '…SandboxRunnerLiveTest'` | محلياً: 7 SKIPPED (`no live runner configured` — المشغّل يرفض البدء بلا cgroup)؛ في CI: فشل بدء المشغّل (أعلاه) | محلية + CI | `logs/test-full-final2.log` | **NOT VERIFIED** |
| **8** PoC المسار B: `BinderProxy` لا يُلقى إلى صنف محلي | `app/src/androidTest/…/IsolatedBrokerService.kt` (بروتوكول `onTransact` صريح بـ 9 رموز)، `IsolatedProcessSandboxTest.kt` (العميل لا يمسك إلا `BinderProxy`؛ `theClientOnlyEverHoldsABinderProxy`)، `app/src/androidTest/AndroidManifest.xml` | `IsolatedProcessSandboxTest` (9) | `./gradlew :app:compileDebugAndroidTestKotlin` | يُترجَم ✓. على المحاكي في CI (مرتان): `ClassCastException` **لم تعد تحدث**؛ لكن 5 اختبارات (`b6`, `ipc`, `b1`, `b3`, `b2`) تفشل بـ `DeadObjectException`: العملية المعزولة ميتة عند وصول أول اتصال، حتى بعد 5 محاولات ربط لكل اختبار (`the isolated process was dead on arrival after 5 binds`)، بينما تنجح `unbindingEndsTheIsolatedProcess` و`b5` واختبار الخدمة غير الموجودة | CI (`Instrumentation E2E on Emulator`) | `actions/runs/53172142858/job/164656513633` | **FAILED** (الخلل الأصلي أُصلح؛ عيب جديد في بيئة المحاكي غير مُفسَّر بعد، سجل `logcat` غير متاح) |
| **9** واجهة التشغيل مربوطة بحالة وقت التشغيل | `SandboxRunCard.kt` (نموذج صافٍ)، `SandboxTerminalService.kt` (`RunView` كامل، `lastRefusal`، إلغاء يُعاد حتى يُسجَّل التشغيل)، `ExtensionsViewModel.kt` (`terminalCard` مشتق، إلغاء مرتبط بـ `terminalRun`)، `ExtensionsScreen.kt` (`RunCardStrip` + زر «ألغِ هذا التشغيل»)، `MainAppScreen.kt` (التوصيل)، `CodingToolchainService.kt` (تذييل الدليل في نتيجة الأداة)، `IsolatedExecutionRunnerPort.kt` (`FailureCause`)، سلاسل `values`/`values-en` | `SandboxRunCardTest` (9: كل حالة، الثقة، الحدود، سبب المشكلة، الإلغاء المبكر، الإلغاء المرتبط بمعرّف واحد، تذييل المحادثة)، `ExtensionsViewModelTest` (3 جديدة: انتظار الموافقة، الحالة النهائية والدليل، إلغاء التشغيل الحي فقط) | `./gradlew :app:testDebugUnitTest --tests 'com.example.application.governed.Sandbox*' --tests 'com.example.presentation.viewmodel.ExtensionsViewModelTest'` | 97 اختباراً: 90 ناجح، 0 فاشل، 7 SKIPPED (الحي) | محلية | `logs/test-ui-15.log` | **VERIFIED** (منطق الواجهة) · العرض على شاشة: **NOT VERIFIED** (لا جهاز) |
| **10** اختبارات إضافية | — | فشل cgroup/الذاكرة/العمليات/المعالج (`CgroupFailClosedTest`, `RunnerTest` cgroup ×4)، فشل تثبيت seccomp، معمارية غير مدعومة، رقم syscall خاطئ (`test_tables_match…`, `test_the_numbers_that_differ…`)، فشل فحص الصلاحيات، هروب عملية (`test_files_are_per_run…`, `test_background_processes_die…`, `test_the_run_cgroup_is_removed…`)، قتل الأبناء، سباق إلغاء/مهلة (`test_a_cancel_racing_the_deadline…`)، تشغيلات متزامنة (`test_two_concurrent_runs…`)، إعادة تشغيل المشغّل (`test_a_runner_restart_forgets_run_ids…`)، انقطاع الشبكة (`SandboxRunnerLiveTest.a dropped connection…`, `SandboxRunCardTest` CONNECTION_LOST)، شهادة غير صالحة/بصمة SPKI مختلفة (`SandboxRunnerLiveTest` TLS)، موافقة قديمة/مُعاد تشغيلها ومخطط/بيان معدَّل وروابط وعبور مسارات (SandboxSecurityTest الموجودة: `an approval is void when…`, `secret-looking content, traversal…`, `only the listed files leave…`)، مخرجات ضخمة (`test_output_capture_is_bounded_by_construction`)، تطبيق جزئي وتراجع (`SandboxLifecycleAndStagingTest`) | كما أعلاه | كلها موجودة؛ نتيجتها ضمن الأرقام أعلاه | محلية | السجلات أعلاه | **VERIFIED** محلياً حيث تسمح البيئة، وما يعتمد على cgroup/المشغّل الحي **NOT VERIFIED** |
| **11** لا تراجع عن ضمان قائم | — | مجموعة الوحدة الكاملة | `./gradlew :app:testDebugUnitTest` | 2221 اختباراً: 2220 ناجح، **1 فاشل** (`GovernanceViewModelTest.grantAlwaysForApproval…`: «Condition not met within 5000ms» تحت الحمل؛ ينجح وحده في 32ث — `logs/test-gov-1.log`)، 7 SKIPPED (الاختبار الحي) | محلية | `logs/test-full-final2.log` | **VERIFIED** (بلا فشل مرتبط بالصندوق) |
| **14** الباتش | `ai-v0-agent-sandbox-remediation.patch` + `.sha256` | تطبيق نظيف على `ff8a01a` ثم إعادة الاختبارات الأساسية | `git clone … && git checkout ff8a01a && git am …` | انظر `ai-v0-agent-sandbox-remediation-report.md` | محلية | ملف التقرير | انظر التقرير |

### 8.1 الحدود المعلنة بلا تضليل

- **cgroup v2 (الذاكرة/العمليات/المعالج للشجرة):** مُنفَّذة fail-closed ومُختَبَرة في مسارات الرفض؛ **فرضها الفعلي على نواة بتفويض لم يُختَبَر** هنا (المضيف cgroup v1) ولا في CI (تعريف السير العمل القديم لا يفوّض `subtree_control`).
- **seccomp على aarch64:** الأرقام والمرشّح مطابقان لمصدر النواة، والتنفيذ على عتاد aarch64 لم يُختَبَر.
- **المشغّل الحي + TLS:** الاختبارات مكتوبة ومُترجَمة؛ لم تعمل ضد مشغّل حقيقي في بيئة تملك cgroup.
- **PoC المسار B:** «العملية المعزولة تعمل» مثبت جزئياً على المحاكي (`b5`, الإنهاء عند فك الربط)، وخمس بوابات لم تُثبَت لسبب بيئي غير مُفسَّر. **Path B يبقى NOT ADOPTED**؛ إثبات أن عملية معزولة تعمل ليس إثباتاً بوجود صندوق آمن.
- **أخطر ملاحظة تشغيلية:** تعريف السير العمل القديم على الفرع يُظهر «نجاحاً» زائفاً عندما تفشل مجموعة الاختبار قبل الاستيراد (الأنبوب `| tee` يبتلع رمز الخروج، والفحص يبحث عن كلمة «skipped» فقط). التعريف الجديد يفحص رمز الخروج ويُعلن كل نتيجة؛ رفعه يحتاج صلاحية `workflows` أو تطبيق المالك للباتش.

---

## 9. إعادة الفحص والمعالجة — 2027-01-02 (الجولة الثانية للأمر نفسه)

**خط الأساس:** `fix/agent-sandbox-2@77ee49e99e7268aa00bcff1ff7a449d60d1ec757` — رأس الفرع البعيد فعلاً (PR #17، 8 التزامات فوق `main@d53f35b`). لم يُعدْ أي التزام ولم يُحذف أي منهج؛ لم يُمسّ `main`.
**التسليم:** التزام واحد فوق `77ee49e`، باتش `ai-v0-agent-sandbox-remediation.patch` وبصمته في `.sha256` (25 ملفاً: +1,420/−172).

### 9.1 ما وجده الفحص قبل التعديل

- الشجرة المحلية للجولة السابقة كانت تشمل كل ما على الفرع البعيد وزيادة؛ لكن **الفرع البعيد نُقل قطعاً وناقص**: يفتقد التزام «بطاقة التشغيل» (`SandboxRunCard.kt` و`SandboxRunCardTest.kt` وتغييرات الواجهة)، ونسخة `tools/sandbox-runner/test_server.py` عليه **تالفة بالنقل** (محارف `\"` حرفية خارج سلاسل نصية) فلا تُستورد — ولذلك أظهرت وظيفة Python القديمة في CI «نجاحاً» زائفاً في 16 ثانية (`actions/runs/53172143039`).
- كود البنود P0 (3.1–3.3، 4، 5) **سليم في الشجرة الحالية** (أُعيد فحصه سطراً بسطر: `CgroupV2.prepare` يكتب كل حد ويقرأه من النواة ويرفع `CgroupUnavailable` قبل أي `Popen`؛ `attach_self_and_verify` يتحقق من التحاق العملية بمجموعة التشغيل قبل `exec`؛ `destroy` يقتل ما بقي ويزيل المجموعة؛ `main()` يرفض الإقلاع بلا cgroup مُفوَّض أو بفحص ذاتي فاشل؛ جداول seccomp لكل معمارية من مصدر Linux v6.6؛ كل فحص صلاحيات له حُكمه المستقل).
- **موانع القبول الحقيقية كلها بيئية/إثباتية:** (أ) الحاوية المحلية cgroup v1، والنواة ترفض تركيب cgroup2 داخل user namespace (`EPERM`، جرُّب فعلاً) → لا إثبات محلي لفرض `memory.max`/`pids.max`/`cpu.max`. (ب) دفع ملف `.github/workflows/` مرفوض لتطبيق GitHub (بلا صلاحية `workflows`). (ج) محاولة دفع ملفي الإصلاح عبر الموصل في هذه الجولة **لم تُنفَّذ**: انتهت مهلة تأكيد المالك في الواجهة، فلم يتغير الفرع البعيد. (د) PoC المسار B على محاكي CI: آخر تشغيل (`53172142858`) فشل في 5 اختبارات.

### 9.2 تشخيص عطل PoC على المحاكي

ترتيب تنفيذ JUnit (حسب تجزئة اسم الاختبار) هو: `b6, ipc, b1, theClient, b3, b2, unbinding, missing-service, b5`. الاختبارات الخمسة الفاشلة هي **أول خمسة** في هذا الترتيب، والبقية تنجح: أي أن أول عمليات الربط في بداية تشغيل الصف تُسلَّم اتصالاً لا يجيب عند أول معاملة (`DeadObjectException`) ثم يستقيم الأمر بعد نحو دقيقة إلى دقيقتين — حالة زمنية في بداية التشغيل لا خصيصة اختبار بعينه (وفي تشغيل أسبق كان `b2` ضمن الفاشلة). فحص كود Android 14 (`ActiveServices`, `OomAdjuster`) لم يحدد آلية القتل؛ سجل `logcat` غير متاح دون تسجيل دخول. لذلك عُدِّل **مهار الاختبار لا أي بوابة أمنية**: لا يُستخدم ربط إلا بعد أن تجيب العملية المعزولة فعلاً (ميزانية 150 ث، نافذة استقرار ثانيتان، تتراجع بخطوات 1–5 ث)، وكل ربط لا يجيب يُسجَّل (أي callback أبلغ النظام: `connected/disconnected/bindingDied/nullBinding`، وأهمية عملية العميل وذاكرتها) ويظهر في رسالة الفشل إن لم تُجب أي عملية. البوابات تُقاس على عملية حيّة فقط؛ لم تُحذف بوابة ولم تُخفَّف.

### 9.3 سجل المتطلبات

الأمر: `s2_gradle.sh` هو غلاف Gradle (JDK 21، `--no-daemon`، `TZ=UTC`). **البيئة المحلية:** حاوية Linux، نواة 5.10.134، مضيف cgroup v1، `/proc` مقنّع، bubblewrap 0.13.1، بلا محاكي/KVM.

| المعرف | ملفات التنفيذ | الاختبارات | الأمر | النتيجة الفعلية | البيئة | الدليل | الحالة |
|---|---|---|---|---|---|---|---|
| 3.1 cgroup fail-closed | `tools/sandbox-runner/server.py` | `CgroupFailClosedTest` (7) | `python3 -m unittest -v test_server` | 7/7 ناجحة (`popen.assert_not_called()` في كل مسار رفض) | محلية | `logs/r9-py.log` | **VERIFIED** (مسارات الرفض) |
| 3.1b cgroup حقيقي + تنظيف | كما أعلاه | `test_tree_memory_limit…`, `test_process_count_limit…`, `test_cpu_quota…`, `test_the_run_cgroup_is_removed…` | كما أعلاه | 4 **SKIPPED** (`cgroup v2 delegation unavailable here`) | محلية | `logs/r9-py.log` | **NOT VERIFIED** |
| 3.2 حصة CPU (`cpu.max` للشجرة ≠ `RLIMIT_CPU`) | `server.py`: `enforcement_map`, `enforcement_evidence`, `_cpu_within_quota` | `test_cpu_quota_is_enforced_by_cpu_max_on_the_whole_process_tree`؛ `an ordinary…`/`the policy digest…` | كما أعلاه + `SandboxPolicyUnitTest` | آلية مُنفَّذة ومُفصلة عن `rlimit_cpu` في الدليل؛ الاختبار القياسي SKIPPED | محلية | `logs/r9-py.log` | **PARTIAL** |
| 3.3 دليل كل تشغيل | `server.py` (`enforcement_evidence`)، `IsolatedExecutionRunnerPort.kt`، `McpSandboxRunnerAdapter.kt`، `SandboxRunCard.kt` | `EnforcementEvidenceTest` (6)، `SandboxRunCardTest` (9) | Python كما أعلاه؛ `:app:testDebugUnitTest --tests '…Sandbox*'` | ناجحة (requested/configured/verified/unavailable) | محلية | `logs/r9-py.log`, `logs/r9-kotlin-sandbox.log` | **VERIFIED** |
| 4 seccomp لكل معمارية | `server.py`، `gen_syscalls.py`، `kernel/syscall_numbers.json` | `SeccompTableTest` (8) | كما أعلاه | 8/8 ناجحة؛ تنفيذ المرشّح على نواة aarch64 لم يُختَبَر | محلية | `logs/r9-py.log` | **VERIFIED** (x86_64) · aarch64 **PARTIAL** |
| 5 استقلال فحوص الصلاحيات | `server.py`: `self_test_specs`, `check_sandbox`, `main` | `SelfTestIndependenceTest` (5) | كما أعلاه | 5/5 ناجحة | محلية | `logs/r9-py.log` | **VERIFIED** |
| 6 CI على Linux حقيقي | `.github/workflows/sandbox-runner.yml` (في الباتش) | كامل `test_server.py` + `SandboxRunnerLiveTest` | — | **لم يعمل**: الملف غير موجود على الفرع (403 `workflows`)، ومحاولة دفع الإصلاحات لم تُنفَّذ (مهلة تأكيد المالك) | CI | §8 | **NOT VERIFIED** |
| 7 المشغّل الحي + TLS/SPKI | `SandboxRunnerLiveTest.kt` (7)، `TlsPinning.kt`، `SandboxFixture.kt` | 7 اختبارات حية | `:app:testDebugUnitTest --tests '…SandboxRunnerLiveTest'` | 7 **SKIPPED** محلياً (`no live runner configured`: المشغّل يرفض الإقلاع بلا cgroup)؛ في CI فشل إقلاع المشغّل | محلية + CI | `logs/r9-kotlin-sandbox.log` | **NOT VERIFIED** |
| 8 PoC المسار B | `app/src/androidTest/…/IsolatedBrokerService.kt`، `IsolatedProcessSandboxTest.kt`، `AndroidManifest.xml` | 9 | `:app:compileDebugAndroidTestKotlin`؛ E2E في CI | يُترجَم ✓؛ آخر تشغيل CI فشل في 5 (النسخة السابقة)؛ النسخة الحالية **لم تُشغَّل** | CI | `actions/runs/53172142858/job/164656513633` | **NOT VERIFIED** (وآخر نتيجة معروفة FAILED) |
| 9 واجهة التشغيل | `SandboxRunCard.kt`، `SandboxTerminalService.kt`، `ExtensionsViewModel.kt`، `ExtensionsScreen.kt`، `MainAppScreen.kt`، `CodingToolchainService.kt` | `SandboxRunCardTest` (9)، `ExtensionsViewModelTest` | `:app:testDebugUnitTest --tests '…Sandbox*' --tests '…ExtensionsViewModelTest'` | 93: 86 ناجح، 0 فاشل، 7 SKIPPED (الحي) | محلية | `logs/r9-kotlin-sandbox.log` | **VERIFIED** (منطق الواجهة) · العرض **NOT VERIFIED** |
| 10 اختبارات إضافية | — | المذكورة في §8 | — | موجودة؛ ما يعتمد على cgroup/الحي **NOT VERIFIED** | محلية | §8 | كما في §8 |
| 11 لا تراجع | — | الوحدة الكاملة | `:app:testDebugUnitTest` | 2221: 2212 ناجح، 7 SKIPPED (الحي)، **2 فاشل** بحكم التوقيت تحت الحمل (`NavigationModesTest` MODES-13 مهلة Compose 30ث، `RadarViewModelTest` انتظار 5ث) وكلانهما ينجح وحده (40/40؛ نجاح) — لا علاقة لهما بالصندوق | محلية | `logs/r9-full-unit.log`, `logs/r9-flakes*.log` | **VERIFIED** |
| بناء التطبيق | — | — | `:app:assembleDebug :app:bundleRelease :app:lintDebug` | **لم يُعَد في هذه الجولة**: مصادر التطبيق (`app/src/main`) مطابقة بايتاً لبايت للشجرة التي بُنيت وفُحصت في §8 (APK وAAB ناجحان؛ lint 11 خطأً سابقاً و0 جديدة)؛ التغيير الوحيد منذئذ في ملف اختبار instrumentation | محلية | `git diff 9834645 HEAD` (ملف واحد) | **VERIFIED** (بالاستناد إلى بناء §8 على المصادر نفسها) |
| 14 الباتش | `ai-v0-agent-sandbox-remediation.patch` + `.sha256` | تطبيق نظيف على `77ee49e` وإعادة الاختبارات الأساسية | `git clone … && git checkout 77ee49e && git am …` | انظر §9.4 | محلية | `ai-v0-agent-sandbox-remediation-report.md` | انظر التقرير |

### 9.4 الحكم

**REJECTED كإغلاق للعقد** (لا كحكم على الكود): لا يزال هناك نقص في الإثبات لمتطلبات إلزامية — فرض حدود cgroup على نواة تسمح بالتفويض، المشغّل الحي مع TLS/SPKI، وPoC المسار B على المحاكي — وآخر نتيجة CI معروفة للـ PoC فاشلة. ما يرفع الحكم: (1) تطبيق الباتش على الفرع أو منح تطبيق GitHub صلاحية `workflows`، ثم (2) تشغيل سير العمل `sandbox-runner.yml` و`E2E Device Tests` على الالتزام الناتج وقراءة نتائجهما. لا يوجد أي fallback أمني ولا ضابط مُخفَّف في هذه الجولة.
