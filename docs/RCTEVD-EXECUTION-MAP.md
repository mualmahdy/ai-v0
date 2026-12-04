# RCTEVD — المرحلة صفر: خريطة التنفيذ وإعادة التحقق

> **المستند:** تقرير المرحلة صفر لأمر التنفيذ الهندسي RCTEVD (Real Coding Task
> Execution & Verified Delivery).
> **أساس التحقق:** `main` @ `c221bea310a28deaf3e63299f2b5a49e924fd05b` (دمج PR #4 —
> جولة FIW Continuation، 1687 اختباراً/صفر فشل وقت الدمج).
> **فرع العمل:** `rcte-implementation` (منشأ من `main` HEAD نفسه — لا أعمال سابقة عليه).

---

## 1. مكونات المرجع — الحالة الفعلية (أُعيد التحقق منها من المصدر مباشرة)

| # | المكون | المسار | الحالة الفعلية |
|---|--------|--------|----------------|
| 1 | `CapabilityRadarService.kt` | `application/radar/` | **يعمل** — مسار اشتقاق كامل (تسجيلات → موارد حية → أدلة → حالة → فجوات → تغيّرات → توصيات → لقطة مستديمة)، مشترك في نفس ناقل أحداث التنفيذ، ويوفر `checkCapability` لمحرك القرار. |
| 2 | `ComponentRegistry.kt` | `application/registry/` | **يعمل جزئياً** — `registerTool` ينشئ `ResourceRecord` بقدرة ثابتة `TOOL_EXECUTION` فقط (السطر 88) بينما `getCapabilityDescriptors` يستخدم `decl.providedCapabilities` — تناقض بين المسارين (فجوة G1). |
| 3 | `ToolModels.kt` | `domain/core/tools/` | **يعمل** — `ToolDeclaration.providedCapabilities` موجود وقيمته الافتراضية `TOOL_EXECUTION`، وتعريفات أدوات البرمجة والمهارات والمهارات MCP تملؤه فعلياً. |
| 4 | `Capability.kt` | `domain/core/capability/` | **ناقص** — يفتقر إلى `BUILD_EXECUTION` و`TEST_EXECUTION` و`WORKFLOW_ORCHESTRATION` المطلوبة في جدول بوابة القرار (§4.4) وبوابة المرحلة الرابعة (فجوة G2). مفردات حالة الرادار `OperationalCapabilityState` (UNKNOWN/PLANNED/AVAILABLE/PARTIAL/DEGRADED/BLOCKED/FAILED/DISABLED/DEPRECATED) مستوفاة أصلاً. |
| 5 | `DecisionService.kt` | `application/decision/` | **ناقص** — `applyCapabilityGate` يمرر UNKNOWN/PARTIAL/PLANNED/DISABLED/DEPRECATED بلا اعتراض (السطر 883)، و`capabilityGatedBy` يسند كل أفعال الأدوات إلى `TOOL_EXECUTION` بغض النظر عن العملية المطلوبة (فجوتا G3/G4). |
| 6 | `TaskContractResolver.kt` | `application/decision/` | **ناقص** — طلب قصير مثل "Build a settings screen"/"أنشئ شاشة إعدادات" لا يطابق أي كلمة مفتاحية برمجية فيصنف CHAT بسبب حد الطول (≤120 حرفاً)، ووضع QUICK_CHAT يفرض عقداً توليدياً بصرف النظر عن الطلب القابل للتنفيذ (فجوتا G6/G7). |
| 7 | `TaskIntentModels.kt` | `domain/core/task/` | **يعمل** — فئات النية والعقود ومصنع `TaskContracts` متكامل. |
| 8 | `CodingToolchainService.kt` / `GovernedCodingToolAdapter.kt` | `application/governed/` | **يعملان** — أدوات ملفات حقيقية (read/write/patch/rename…) عبر مسار حوكمي واحد. |
| 9 | `IsolatedExecutionRunnerPort.kt` | `domain/ports/execution/` | **العقد موجود** (D-FIW-1) — عقد إدماج كامل (submit/events/status/cancel) بمتطلبات عزل موثقة. |
| 10 | `HonestUnavailableRunnerAdapter.kt` | `infrastructure/tools/` | **يعمل كما صُمم** — رفض صريح + تدقيق لكل طلب؛ لا مُشغّل حقيقي (يستلزم بنية تحتية خارجية). |
| 11 | `ExecutionService.kt` | `application/execution/` | **ناقص** — `executePlanAction` يولّد خطة نصية ثم يبني `WorkflowPlan` **ويرميه**: لا يُنفَّذ ولا يُحفظ ولا يستهلكه أحد (الفجوة الجوهرية G8). |
| 12 | `WorkflowEngine.kt` | `application/orchestration/` | **يعمل** — بوابة تحقق (دورات/تبعيات معلقة/عقد تدفق بيانات)، استئناف مستديم، تثبيت مساحة عمل، تزامن محدود، حساب مقاييس فعلي. يفتقد فحص تكرار معرفات الخطوات وحدّ عدد الخطوات (G13). |
| 13 | `WorkflowsViewModel.kt` | `presentation/viewmodel/` | **يعمل** — مسار بناء/حفظ/تنفيذ/استئناف حقيقي فوق المحرك. |
| 14 | واجهات المهام/المحادثة/الملفات (`TasksScreen`/`ChatWorkspace`/`FilesScreen`) | `presentation/ui/` | **تعمل** — مركز تنفيذ مستقل (PR #4: `ExecutionInspectionService` + `execution_detail/{taskId}`). |
| 15 | `ChatCapabilities.kt` | `presentation/state/` | **ناقص** — مؤشر CODE_CREATION متاح بمجرد وجود نموذج لغوي نشط دون تمييز مستويات (تأليف/تحليل/تحقق/مهمة موثقة) (G9). |
| 16 | `SkillRuntime.kt` (`CleanArchitectureScaffolderSkill`/`SecurityAuditorSkill`) | `infrastructure/skills/` | **ناقص** — السقالة تعيد Success كاملة حتى لو فشلت كل الكتابات؛ المدقق الأمني يقدم فحص Regex كتدقيق شامل (G10/G11). |
| 17 | `ExtensionManager.kt` | `application/extension/` | **يعمل** — يسجل المهارات بقدراتها المعلنة؛ لا يسجل أدوات خوادم MCP غير المتحقق منها (صادق). |
| 18 | `AppContainer.kt` | `presentation/di/` | **يعمل** — نقاط الربط المتأخرة موجودة ومرتبة (radar/delegation/RAG/telemetry/economic). |

## 2. مسارات التنفيذ الحقيقية (المتحقق منها بتتبع الاستدعاءات)

1. **المحادثة → التنفيذ:** `StudioViewModel` → `ExecuteAgentTaskUseCase` →
   `AgentOrchestrator` (يستدعي `TaskContractResolver.resolve` بوضع المحادثة + الوكيل
   + الطلب) → عقد المهمة يقيد فضاء الأفعال → `DecisionService.evaluate`
   (حوكمة ← بوابة القدرات ← البوابة الاقتصادية) → `ExecutionService.executeAction`
   → LLM/أدوات/بحث؛ الأحداث → الرادار + القياس عن بعد.
2. **سير العمل:** `WorkflowsViewModel` → `ExecuteWorkflowUseCase` →
   `WorkflowEngine.executePlan` → `AgentOrchestrator` لكل خطوة + استمرار مستديم.
3. **الأدوات:** `authorizeToolExecution` (سقف أمني، عالم مغلق، فشل مغلق) →
   `tool.execute` → حدث `ToolResult` → الرادار (اليوم: دليل `TOOL_EXECUTION` فقط —
   فجوة G12: `read_file` الناجح لا يثبت `FILE_READ`).
4. **العزل:** عقد D-FIW-1 + رفض صادق؛ لا مُشغّل حقيقي (يستلزم بنية تحتية خارجية).

## 3. الفجوات التي تمنع مهمة برمجية من البداية إلى النهاية

| المعرف | الفجوة | الأثر على المسار الكامل |
|--------|--------|------------------------|
| G1 | `registerTool` يثبّت `TOOL_EXECUTION` في `ResourceRecord` بدل القدرات المعلنة | الرادار لا يرى موارد تسهم في `FILE_READ/FILE_WRITE/…` رغم وجودها — القدرات تظل PARTIAL كذباً |
| G2 | لا وجود لـ `BUILD_EXECUTION`/`TEST_EXECUTION`/`WORKFLOW_ORCHESTRATION` | بوابة القرار لا تستطيع تمثيل بناء/اختبار/تنسيق أصلاً |
| G3 | البوابة تمرر UNKNOWN/PARTIAL/PLANNED/DISABLED/DEPRECATED | تنفيذ بقدرات غير مثبتة (مخالفة §4.4) |
| G4 | بوابة الأدوات عامة (`TOOL_EXECUTION` دائماً) | عملية كتابة ملف لا تتحقق من `FILE_WRITE` |
| G5 | مصنّفان مستقلان (`resolveTaskRequirements` Tier-4 مقابل `TaskContractResolver`) | تصنيفان متناقضان في المسار نفسه |
| G6 | QUICK_CHAT يتجاوز متطلبات مهمة قابلة للتنفيذ | طلب برمجي في وضع سريع يتحول لتوليد نص فقط |
| G7 | حد الطول يسبق الكشف البرمجي | "Build a settings screen" يصنف CHAT |
| G8 | خطة النموذج لا تصل المحرك | لا مسار "خطة → تنفيذ موثق" |
| G9 | مؤشر CODE_CREATION = نموذج لغوي فقط | الواجهة تدّعي قدرة برمجية كاملة بلا أساس |
| G10 | السقالة تعلن نجاحاً عند فشل الكتابة | نجاح زائف موثق |
| G11 | المدقق الأمني يبالغ في وصف فحصه | ادعاء "آمن" بلا أساس |
| G12 | دليل التنفيذ لا يُسند لقدرات الأداة المنفذة | الأدلة لا تبني الحقيقة التشغيلية للقدرات |
| G13 | `validatePlan` بلا فحص تكرار معرفات/حد عدد خطوات | خطط معيبة يمكن أن تقبل |
| G14 | خطة النموذج نص حر بلا Schema منظم (§6.1) | لا تحقق آلي كامل من خصائص الخطوة (يُعالَج جزئياً) |

## 4. الاختبارات القائمة وما تثبته

239 ملف اختبار (≈1699 اختباراً أخضر وقت دمج PR #4). الأغطية ذات الصلة:
`CapabilityRadarServiceTest` (الاشتقاق/الأدلة)، `DecisionEconomicGateTest`
(البوابات)، `WorkflowEngineTest` + `WorkflowEngineGapClosureTest` + `WorkflowPlanDurabilityTest`
(DAG/الاستئناف/التدفق)، `IsolatedRunnerContractTest` (عقد العزل)،
`ChatCapabilityPolicyTest` (سياسة الواجهة)، `WorkflowsViewModelTest`.

**ملاحظة إعادة التحقق:** نتائج التدقيق السابق (المذكورة في أمر التنفيذ كـ"احتمال") ثبتت
كلها على الكود الحالي ما عدا ما يلي: بوابة القرار لديها أصلاً فرعا REPLAN لـ
BLOCKED/FAILED (الأمر وصفها كأضعف مما هي)؛ و`ComponentRegistry.getCapabilityDescriptors`
ينشر القدرات المعلنة أصلاً — الخلل محصور في سجل الموارد (`registerTool`).

## 5. ما سيُعدَّل مقابل ما سيُعاد استخدامه

**تعديل جراحي:** `ComponentRegistry`، `Capability`، `CapabilityRadarService`،
`DecisionService`، `TaskContractResolver`، `ExecutionService`، `WorkflowEngine`
(تحقق إضافي)، `SkillRuntime`، `ChatCapabilities`، `AppContainer` (ربط) + اختبارات جديدة.

**إعادة استخدام كاملة:** `WorkflowEngine` (لا محرك جديد)، `WorkflowPersistenceService`،
`ExecuteWorkflowUseCase`، مسار `AgentOrchestrator`، `IsolatedExecutionRunnerPort`
والرفض الصادق (يبقى)، حوكمية القبول، واجهات التنفيذ القائمة.

**يستلزم بنية خارجية (يبقى صادقاً غير متاح):** مُشغّل معزول حقيقي لـ
BUILD/TEST/SHELL (D-FIW-1) — لا يُرفع الحظر دون عزل قابل للإثبات.

## 6. بوابة المرحلة صفر — الحكم

خريطة التنفيذ واضحة: الفجوات ال14 معرّفة بدقة، وما سيُعدّل وما يُعاد استخدامه
وما يستلزم بنية خارجية محدد. **البوابة مستوفاة — الانتقال إلى المرحلة الأولى.**

---

## 7. مسار التنفيذ الفعلي (الجولة التصحيحية — 13 خطوة بمسارات الشيفرة)

> هذا القسم يوثّق المسار الإنتاجي الفعلي كما هو موجود في الشيفرة (لا مسار مفترض)،
> من استقبال طلب المستخدم حتى تحديد إتمام المهمة أو فشلها.

| # | الخطوة | المكون الفعلي (ملف/خدمة) | ملاحظة التحقق |
|---|--------|--------------------------|----------------|
| 1 | استقبال طلب المستخدم | `presentation/viewmodel/StudioViewModel.kt` (وضع AGENT) ووضع المحادثة السريعة (QUICK_CHAT) ← `application/usecases/ExecuteAgentTaskUseCase.kt` | الإدخال يحمل `chatMode` + `rawPrompt` داخل `TaskInput.parameters`؛ دليل تأريض المرفقات يُدمج في `rawPrompt` (سلوك Task-2 §6 القائم) — والمصنّف يتجاهله عند التصنيف (انظر الخطوة 2) |
| 2 | تصنيف النية | `application/decision/TaskContractResolver.kt::classifyWithSource` — المصنّف الوحيد؛ **النية الصريحة للمستخدم أولاً** (الجولة التصحيحية §4.1: تخصص الوكيل يعايِر الطلب الغامض فقط ولا يغيّر نية صريحة؛ §4.2: سؤال المستجدات «ما هي أخبار…/What is the latest news?» مهمة بحث لا محادثة؛ الطلبات المركبة تحتفظ بشق التنفيذ؛ **أدلة المرفقات المولدة من التطبيق تُتجاهل عند التصنيف** — `stripAttachmentEvidence`: كل ما بعد أول وسم `<user_attachment`/`<user_folder` دليل للنموذج لا نية للمستخدم، وتصنيف الطلب يقرأ نص المستخدم النظيف فقط) | سطر الاستدعاء الإنتاجي: `AgentOrchestrator.kt` (`taskContractResolver.resolve(chatMode, agent, rawPrompt, isWorkflowStep)`)؛ الطبقة الرابعة في `DecisionService.resolveTaskRequirements` تفوّض للمصنّف نفسه |
| 3 | تكوين TaskContract | `TaskContractResolver.resolve` ← `domain/core/task/TaskIntentModels.kt::TaskContracts.forCategory` — العقد (الفئة + القدرات المطلوبة + الأفعال المسموحة/الممنوعة) يقيّد فضاء الأفعال **قبل** الترتيب، ومصدر التصنيف يرافق العقد في `rationale` (القاعدة 8) | الفئة ومصدرها ينتجان من قرار واحد (`PromptClassification`) — لا اشتقاق ثانٍ يمكن أن يخالفه |
| 4 | استخراج القدرات المطلوبة | `application/decision/DecisionService.kt::resolveTaskRequirements` — Tier 1 (TaskSpecification) ← Tier 2 (requirements) ← Tier 3 (parameters) ← Tier 4 (تفويض إلى المصنّف نفسه: توحيد فهم المهمة §5) | Tier 4 يستدعي المصنّف نفسه بـ`agent=null` — لا مصنّفان متناقضان |
| 5 | اختيار الوكيل والموارد | `AgentOrchestrator` (الوكيل المعيّن) + `domain/core/capability/ResourceCapabilityGraph.kt` (موارد/أدوات من `application/registry/ComponentRegistry.kt` عبر `DurableResourceRegistryService`) — مرشحو الأفعال في `DecisionService.generateCandidateActions` | سجل الأداة ينشر `providedCapabilities` المعلنة فعلياً (لا TOOL_EXECUTION وحدها) |
| 6 | تكوين AdmissibleActionSet | `domain/core/decision/AdmissibleActionSet.kt::filter` (العقد + `agentAllowedCapabilities` + `effectiveAutonomyPolicy`) قبل الترتيب في `evaluate()` | QUICK_CHAT توليدي فقط للطلبات المحادثاتية؛ الطلب القابل للتنفيذ يحتفظ بعقده (لا تجاوز) |
| 7 | بوابة الأمن والموافقة | `DecisionService.enforceGovernance` (SecurityGuardService — الأمن أولاً، فشل مغلق: DENY ← ASK_USER) + موافقة الأدوات الحساسة في `application/governed/CodingToolchainService.kt` (`requiresHumanConsent` ← `HumanApprovalGate`) | الأمن يسبق بوابة القدرة والميزانية؛ الدمج البشري إلزامي للأدوات الحساسة |
| 8 | بوابة القدرة | `DecisionService.applyCapabilityGate` — لكل قدرة يتطلبها **الهدف الفعلي للعملية** (`requiredCapabilitiesFor`: القدرات المعلنة للأداة المنفَّذة — المصدر الإنتاجي الافتراضي السجل المرجعي الموثوق خلف `resourceCapabilityGraph` و`toolCapabilitiesProvider` نقطة تجاوز + القدرة العامة للفعل)؛ الحالة من `application/radar/CapabilityRadarService.kt::checkCapability` — **fail-closed**: AVAILABLE يمر، DEGRADED وفق سياسة موثقة فقط، وكل ما عدا ذلك (PLANNED/UNKNOWN/PARTIAL/BLOCKED/FAILED/DISABLED/DEPRECATED) ← REPLAN صريح يسمّي القدرة وحالتها | `run_tests` يعلن TEST_EXECUTION (وليس SHELL_EXECUTION)؛ TOOL_EXECUTION وحدها لا تكفي؛ QUICK_CHAT ليست منفذاً للتجاوز |
| 9 | بوابة الميزانية | `DecisionService.applyEconomicGate` (`application/budget/EconomicGovernanceService.kt`: DENIED←REPLAN، APPROVAL_REQUIRED←ASK_USER، لا إنفاق صامت) بهوية مساحة العمل المثبّتة (Stage 3A) | الموافقة الاقتصادية لا تمنح أبداً إذناً منعه الأمن |
| 10 | تمرير العملية إلى أداة التنفيذ | `application/execution/ExecutionService.kt::executeAction` — LLM/بحث/ذاكرة/أدوات/مهارات/خطط؛ الأدوات عبر `CodingToolchainService` (عالم مغلق، `authorizeToolExecution`)؛ `run_code`/`run_tests` عبر عقد المُشغّل المعزول `domain/ports/execution/IsolatedExecutionRunnerPort.kt` فقط (رفض صادق حتى يوجد عزل حقيقي) | لا استدعاء للمشغّل قبل اجتياز البوابات (7←9) — الاختيار REPLAN لا يصل المحوّل إطلاقاً؛ رسالة LLM تحمل `rawPrompt` كاملاً بما فيه دليل المرفقات |
| 11 | تسجيل النتائج والأدلة | أحداث `ExecutionEvent` على الناقل الواحد ← `telemetry` + `CapabilityRadarService` (الدليل يُسند إلى قدرات الأداة المنفَّذة فعلياً: read_file←FILE_READ، run_tests←TEST_EXECUTION) + اقتصاد (تسوية الحجوزات) | الدليل يبني الحقيقة التشغيلية للقدرة — لا دليل TOOL_EXECUTION فقط |
| 12 | التحقق من مخرجات المهمة | `application/execution/ExecutionInspectionService.kt` (مركز التنفيذ — D-FIW-8: فحص الخطوات/الأحداث/الأدلة لكل تنفيذ عبر `execution_detail/{taskId}`) | الفحص يقرأ الحالة المستديمة — لا ادعاء نجاح بلا سجل |
| 13 | تحديد شروط الإتمام أو الفشل | حلقة `AgentOrchestrator` المغلقة: أفعال التحكم (COMPLETE/STOP/RETRY/ASK_USER)، سقف الخطوات، المهلة الصادقة، والنتيجة النهائية (نجاح/مُتدهورة مع سبب/فشل) إلى نهاية الدورة في `StudioViewModel` وواجهة التنفيذ | النتيجة المُتدهورة تُعلن نفسها كذلك — لا نجاح زائف |

## 8. حالة الجولة التصحيحية (ما أُغلق فوق التنفيذ الموجود)

1. **إصلاح تجميعي:** `infrastructure/skills/SkillRuntime.kt` — `return when` غير
   القانوني داخل lambda غير inline (كان يمنع تجميع الفرع كله؛ اختبارات القبول
   السابقة لم تكن قد جُمِّعت قط).
2. **أسبقية النية على تخصص الوكيل (§4.1):** ربط الوكيل (coder/researcher) لم يعد
   يفرض تصنيفاً؛ صار تفضيل حاسم للطلب الغامض فقط، وموثّقاً في مصدر التصنيف.
3. **تعارض الشرح/البحث (§4.2):** سؤال المستجدات داخل إطار شرح ← مهمة بحث؛
   «ما هي»/«What is» وحدها لم تعد تجعل الأخبار محادثة؛ وكلمة news في سياق أمري
   («أنشئ شاشة عرض الأخبار») لا تجعل الطلب بحثاً.
4. **الطلبات المركبة:** فعل أمري موجود ← شق التنفيذ لا يسقط («اشرح لي الاختبار
   ثم أصلح الاختبار الفاشل» ← CODING_TASK) — موثق ومختبر.
5. **مصدر التصنيف (§4.4):** الفئة ومصدرها ينتجان من قرار واحد
   (`PromptClassification`) — استحالة الاختلاف بنيوياً، والاختبار يتحقق من
   اتساق الفئة والعقد والقدرات المطلوبة والمصدر معاً.
6. **اختبارات القبول للحالات المتقاطعة (§9):** مصفوفة النية كاملة (الأخبار،
   الوكيل مقابل النية، المركبة، QUICK_CHAT)، بوابة القدرة (TOOL_EXECUTION
   وحدها لا تكفي، QUICK_CHAT ليست منفذاً، لا استدعاء للمشغّل قبل البوابات،
   المتاح يمر والحساسة تبقى محجوبة)، تصريحات الرادار (كل قيمة CapabilityType
   معلنة — لا UNKNOWN؛ BUILD/TEST_EXECUTION تبقيان PLANNED حتى مع مورد
   وأدلة نجاح — التسجيل لا يصنع AVAILABLE).
7. **إصلاح انحدار P5 (اكتُشف بالتشغيل الفعلي):** توحيد العقد (G5) جعل عقد
   المهمة مرجعَ متطلبات القبول (الطبقة الرابعة تفوّض للمصنّف الوحيد)، فانكشف
   أن دليل تأريض المرفقات المُدمَج في `rawPrompt` كان أسطره وطوله (حتى 24
   ألف حرف) يرفعان طلباً قصيراً («لخص الملف المرفق» + أدلة) إلى عقد
   COMPLEX_TASK الذي يتطلب REASONING، فترفض بوابة القبول الكلية موارد LLM
   لا تعلن REASONING («لا يوجد مورد LLM متاح» — بلا أي استدعاء نموذج).
   الإصلاح: المصنّف نفسه يتجاهل الأدلة المولدة من التطبيق عند التصنيف
   (`stripAttachmentEvidence` — كل ما بعد أول وسم `<user_attachment`/
   `<user_folder` دليل للنموذج لا نية) — فالعقد يُصنّف من طلب المستخدم
   النظيف حصراً، والدليل يظل يصل رسالة LLM كما هو. مُثبت بانحدار P5 (e2e)
   واختبار مركّز (`GroundingEvidenceSeparationTest`).

## 9. الفجوات المتبقية بصدق (خارج نطاق هذه الجولة أو محكومة ببنية خارجية)

- **لا مُشغّل معزول حقيقي للشيفرة/الاختبارات في هذه الجولة.** BUILD_EXECUTION
  وTEST_EXECUTION وSHELL_EXECUTION تبقى PLANNED في نموذج الرادار، والبوابة
  تمنع تنفيذها (REPLAN) حتى يوجد مشغّل حقيقي بعزل قابل للإثبات يجتاز شروطه
  الأمنية (D-FIW-1/D-RCTE-1). أي اختبار يستخدم أداة وهمية ليثبت «توفر» هذه
  القدرات يبقى دليلاً على آلية البوابة فقط — لا يرفع حالتها.
- **WORKFLOW_ORCHESTRATION:** المحرك حقيقي (تحقق، استئناف مستديم، تثبيت مساحة
  عمل) ومُعلن implemented+uiExposed بصدق، لكن لا يوجد ResourceRecord يحملها،
  فالاشتقاق القائم على الموارد يظهرها PARTIAL (قيد النموذج — مسجل في سجل
  الديون D-RCTE-4)؛ أدلة التشغيل الفعلية (من جسر الخطة←المحرك) تغذي صحتها.
- **من فجوات المرحلة صفر، بقيت خارج نطاق هذه الجولة ولم تُدَّع مغلقة:** G9
  (مستويات مؤشر CODE_CREATION — المتاح بمجرد نموذج نشط دون تمييز التأليف من
  التحقق) وG13 (حدود التحقق من الخطط: تكرار المعرفات/حد عدد الخطوات) وG14
  (Schema كامل مواصفات لكل خطوة — D-RCTE-2). الجسر المنظم CREATE_PLAN←المحرك
  (G8) كذلك لم يُنفَّذ في هذه الجولة؛ الخطة النصية عبر `executePlanAction`
  تبقى المسار القائم.
- الديون التقنية الأخرى مفهرسة في `docs/TECH-DEBT-REGISTER.md`.
