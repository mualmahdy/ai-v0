# agent-sandbox — تقرير الاستكمال (AI-V0-SEC-SBX-02)

**خط الأساس:** `fix/agent-sandbox-2@a942aa6680efc0461b1d9ae04296472a617a4999` (بلا تغيير على `main`).
**الالتزام النهائي:** `الالتزام الوحيد فوق خط الأساس (بصمته في ملف `.sha256` المرفق مع الباتش؛ التقرير لا يستطيع أن يحمل بصمة الالتزام الذي يحتويه)` — باتش واحد ``ai-v0-fix-agent-sandbox-completion.patch`` ببصمة SHA-256 `في `ai-v0-fix-agent-sandbox-completion.patch.sha256` المرفق`.
**تاريخ التحقق:** 2027-01-01. بيئة التحقق: حاوية Linux (نواة 5.10) بلا cgroup v2 مفوَّض وبلا محاكي أندرويد؛ التفاصيل في §4.

**الحالة الإجمالية:** المسار A مُستكمل على مستوى الكود والاختبارات المحلية؛ وبنودٌ فيها **PARTIAL** أو **NOT VERIFIED** مذكورة بالاسم في §2 و§6 ولم تُحوَّل إلى نجاح. المسار B: **قرار بعدم الاعتماد** (§5) مع PoC مكتوب ومُترجَم لكن **NOT VERIFIED** (لا جهاز ولا محاكي في بيئة التنفيذ).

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
