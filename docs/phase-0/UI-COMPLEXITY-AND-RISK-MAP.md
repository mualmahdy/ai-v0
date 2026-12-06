# خريطة تعقيد الواجهات والمخاطر — UI-COMPLEXITY-AND-RISK-MAP

> **المرحلة 0 · المسار الثالث** · التاريخ: 2026-12-06 · خط الأساس: `main` عند `a44d05a5818`. **تحديث 2026-12-07: معمارية التنقل معتمدة ومجمّدة (ثلاثة أنماط — القرار D-14)؛ حُدّثت مراجع المخاطر والمراحل تبعاً لذلك.**
> الأرقام مقيسة من الشجرة مباشرة (`wc -l` / `rg -c 'fun '` / `rg -c '@Composable'`). عدد الأسطر **مؤشر يستدعي مراجعة تقسيم المسؤوليات وليس حكماً آلياً** (المواصفة §2.2).
> **لا يُقترح أي تفكيك في هذه المرحلة — الخريطة أداة تخطيط للمراحل 3-7 فقط.**

---

## 1. مبدأ حاكم مقدماً

قاعدة ADR-6 (خيار ج) وقرارات الإغلاق تمنع: توسيع `MainViewModel`، أو نقل ملكية حالة إلى القشرة، أو إعادة هيكلة بلا مالك. أي اقتراح مستقبلي يجب أن يحترم: **لكل شاشة VM مالك واحد، ولكل VM مجموعة سلوكية (GAP-21)، ولا إعادة تصميم شاشة قبل استخراج/تثبيت مالكها**.

`MainViewModel` الحالية: **159 سطراً** (القشرة الصادقة: بوابة إقلاع + مرايا مساحة/استقلالية + قناة خطأ واحدة) — تقلصت من 2,293 عبر 8 شرائح. **يحظر اقتراح أي نمو لها.**

## 2. الجرد الرئيسي — الملفات المستهدفة بالترتيب

قياسات `a44d05a` (أسطر / دوال / دوال Compose):

| # | الملف | أسطر | دوال | Compose | مالك الحالة (VM) | دخول التنقل |
|---|---|---:|---:|---:|---|---|
| 1 | `presentation/ui/MainAppScreen.kt` | 1,297 | 30 | 14 | القشرة (تجميع 16+ VM) | نقطة التجميع |
| 2 | `screens/studio/ChatWorkspace.kt` | 1,388 | 10 | 8 | StudioViewModel + ChatCapabilitiesViewModel | وجهة أولى (studio) |
| 3 | `viewmodel/StudioViewModel.kt` | **3,634** | 60 | 0 | **هو المالك** | — |
| 4 | `screens/studio/ConversationTimelineView.kt` | 1,509 | 17 | 12 | StudioViewModel (بناء الجدول الزمني) | ضمن المحادثة |
| 5 | `viewmodel/ChatCapabilitiesViewModel.kt` | 1,004 | 20 | 0 | **هو المالك** (القدرات/المرفقات/الاستدعاء المحكوم) | ضمن المحادثة |
| 6 | `screens/settings/SettingsScreen.kt` | 1,002 | 42 | 20 | SettingsViewModel (+ تفويض قيمة/lambda لسياسات الجلسة والاستقلالية والنموذج الدلالي والقفل والمظهر) | ثانوي (settings) |
| 7 | `screens/projects/ProjectsScreen.kt` | 813 | 30 | 15 | ProjectsViewModel | **وجهة أولى (projects)** |
| 8 | `screens/tasks/TasksScreen.kt` | 1,032 | 34 | 16 | WorkflowsViewModel + TasksViewModel + AgentsViewModel (تركيب ثلاثي) | ثانوي (tasks) |
| 9 | `screens/files/FilesScreen.kt` | 1,061 | 38 | 20 | FilesViewModel | ثانوي (files) |
| 10 | `screens/knowledge/KnowledgeScreen.kt` | 791 | 31 | 15 | KnowledgeViewModel | ثانوي (knowledge) |
| 11 | `screens/ProviderServiceManagerScreen.kt` | 1,408 | 43 | 21 | ProvidersViewModel | ثانوي (providers) |
| 12 | `screens/governance/GovernanceScreen.kt` | 974 | 36 | 17 | GovernanceViewModel | ثانوي (governance) |
| 13 | `screens/budget/BudgetScreen.kt` | **1,918** | 62 | 28 | BudgetViewModel | ثانوي (budget) |

## 3. عنقود المحادثة — ما كشفه التدقيق التكميلي ولم يكن في جدول §2.2 من المواصفة

جدول المواصفة أورد «ChatWorkspace.kt مع مكوّنات الاستوديو — عدة ملفات متخصصة» بلا أرقام. الجرد الفعلي:

| المكوّن | أسطر | دوره |
|---|---:|---|
| `StudioViewModel.kt` | 3,634 | زمن تشغيل المحادثة: الجلسات، التنفيذ، البث، الدورات الدائمة، حفظ الجلسة |
| `ConversationTimelineView.kt` | 1,509 | بناء الجدول الزمني للرسائل (أدوار، بث، تفكير، أحداث أدوات) |
| `ChatWorkspace.kt` | 1,388 | السطح المركب: الرأس + الجدول + المؤلفف |
| `ChatSheets.kt` | 946 | لوحات سياق/نماذج/وكلاء + باني/محرر الوكلاء (D-FIW-9) |
| `ChatCapabilityMenu.kt` | 941 | مركز القدرات (مرفقات/أدوات/مهارات/MCP/بحث/معرفة بحالة إتاحة) |
| `TechnicalRenderers.kt` | 918 | عارضات المخرجات التقنية |
| `ChatRichContent.kt` | 630 | المحتوى الغني + **جزيرتا LTR للشيفرات** (347/420) |
| `ChatMarkdown.kt` | 627 | Markdown |
| `StudioScreen.kt` | 546 | غلاف رقيق فوق ChatWorkspace |
| `ChatSyntaxHighlighting.kt` | 455 | تلوين الشيفرات |
| `ChatComposer.kt` | 445 | منطقة الإدخال |
| `SmartArtifactCanvas.kt` | 414 | Canvas المخرجات |
| حزمة `screens/studio` فرعية | **9,227** | |
| `state/ChatCapabilities.kt` | 727 | نماذج حالة القدرات |
| `state/ConversationTimeline.kt` | 574 | نماذج الجدول الزمني + تنسيق الأحجام |
| `ChatCapabilitiesViewModel.kt` | 1,004 | طبقة القدرات |
| `StudioSignal.kt` | 56 | ناقل إشارات الميزة العابر |
| **إجمالي عنقود المحادثة** | **15,222** | عبر 18 ملفاً |

**الدلالة:** المحادثة أكبر مجال منفرد في الواجهة (≈ 66% من أسطر الشاشات الـ22,146 موجودة في مجال المحادثة عالمياً مع خدَمها). هذا يدعم أولوية المرحلة 5 من المواصفة، ويجعل معيار «مساحة العمل المتاحة» في مقارنة التنقل (المسار الرابع) المعيار الأثقل لشاشة المحادثة تحديداً.

## 4. ملكية الحالة — خريطة ViewModels (22 ملفاً، 10,874 سطراً)

قشرة (159) + 11 VM ميزة من مسار ADR-6 (Files 702, Settings 132, Studio 3,634, Sessions 350, Knowledge 297, Governance 482, Providers 589, Radar 171, Decision 207, Workflows 408, Agents 273, Extensions 144, Activity 146) + ما أضيف لاحقاً (Projects 572, Tasks 100, ChatCapabilities 1,004, Budget 895, ExecutionDetail 243, SystemHealth 170, AppLockSettings 140).

- **أنماط ملكية راسخة:** قناة خطأ + بانر تشخيصي محلي قابل للإخفاء لكل ميزة؛ إعادة نطاق flatMapLatest عند تبديل المساحة (لا نزيف من مساحة قديمة)؛ مرايا عرض تُزامن من ناقل StudioSignal لا بحالة مشتركة؛ تفويض «قيمة + lambda» للسياسات العابرة للشاشات.
- **درزتان معروفتان موثقتان (ليستا ديناً جديداً):** `activeAgent` تُقرأ من AgentsViewModel وتُمرر معاملاً للاستوديو/المهام (درزة الشريحة 2/7)؛ مرآة استقلالية الجلسة في القشرة للعرض فقط.

## 5. الاعتماديات بين الأسطح (مقيسة من تركيب NavHost)

- `MainAppScreen` يركّب **16+ VM** ويمررها لـ`WorkspaceNavHost` — أكبر سطح تجميع؛ أي تغيير قشرة (المرحلة 4) يمر من هنا حتماً (TopBar + شريطا التنقل + قنوات snackbar + NavHost).
- شاشات تستهلك أكثر من مالك: Tasks (3 مالكين)، Settings (تفويضات من 4 ميزات)، Explorer (7 مالكين)، Studio (5 مالكين).
- `EXECUTION_DETAIL/{taskId}`: أول مسار بمعامل؛ VM لكل taskId بمفتاح مصنع — يفتح من 3 مداخل (المهام، بطاقة التنفيذ الحي في المحادثة، قسم آثار التنفيذ في النشاط).

## 6. المكونات القابلة لإعادة الاستخدام (رصيد قائم)

`components/WorkspaceComponents.kt` (SectionHeader/StatCard/StatusBadge/InfoRow/EmptyState/MetricBar/DonutChart/ConfirmDialog/BusyIndicator) و`components/StudioComponents.kt` (DiagnosticBanner/TokenBudgetGauge/ExecutionEventTimelineItem) + `ExtendedColors` من الثيم (لا hex داخل ميزة بعد إغلاق D-11 القديم). المرحلة 3 (Tokens/قوالب) **تُوسّع** هذا الرصيد ولا تستبدله.

## 7. نقاط المخاطر الاتجاهية (RTL/LTR) والحجمية

| النقطة | الملف | الخطر | المرحلة المعنية |
|---|---|---|---|
| القشرة كلها تحت تثبيت Rtl واحد | `MainActivity.kt:346` | قلب الاتجاه = قلب نقطة واحدة، لكن **كل** لقطات/اختبارات القشرة تفترض Rtl | 2-4 |
| البطاقات الاقتصادية كثيفة الأرقام والعملات | BudgetScreen / GovernanceScreen | Bidi مختلط (USD/EUR/SDG + أسماء نماذج لاتينية داخل نص عربي) + خطر القص عند EN أطول | 6 |
| الجداول داخل الرسائل | ConversationTimelineView/ChatRichContent | حد ارتفاع وتمرير داخلي (المواصفة §7.3) مع جزيرتي LTR — سلوك الاتجاهين يجب أن يبقى معزولاً | 5 |
| شبكات البطاقات (المزيد/المستكشف) | DashboardScreen/WorkspaceExplorerScreen | إعادة توزيع المراكز (مواصفة §5.2) تغير الشبكة؛ الحفاظ على قابلية الاكتشاف العشر مداخل مثبتة | 2/6 |
| الشريط السفلي/Rail من تصنيف واحد | TopLevelDestinations.kt | تغيير النموذج يُنفذ من التصنيف الواحد (سابقته المقيدة بالاختبار) — أي نمط من الأنماط الثلاثة المعتمدة (تجميد 2026-12-07) يعمل فوق `topLevelDestinations` لا بجانبه | 4 |
| التكيف الحالي بعتبتي M3 (600/840) | `navWidthClassForWidthDp` + اختباران مثبتان | النمطان Side وAdaptive (بالشريط/اللوحة الثانوية) يمتدان هذه الدالة وقيدَي اختبارها — والعتبتان صارتا بقرار التجميد قيمتين أوليتين تخضعان للتحقق (وثيقة التحليل §0.4) | 4 |

## 8. الملفات التي لا يجوز تفكيكها لمجرد عدد الأسطر

- **`StudioViewModel.kt` (3,634):** الأكبر، لكنه مالك واحد متسق (زمن تشغيل المحادثة) فوق خدمات حقيقية، مثبت بـ`StudioViewModelTest` (18+) و`ChatSurfaceRoborazziMatrixTest` ومصفوفات النية AR/EN. التفكيك إن طُلب مستقبلاً فهو قرار منتج/معماري ببوابة اختبارات كاملة — لا «تنظيف أسطر».
- **`SettingsScreen.kt` (1,002):** طولها من 12 فئة أكورديون صادقة (ملاحظات صادقة بدل مفاتيح زائفة) — بنية سليمة، والطول نتيجة تغطية لا تضخم.
- **`ProviderServiceManagerScreen.kt` (1,408) و`BudgetScreen.kt` (1,918):** كثافة بيانات حقيقية (معالج ربط بسبع خطوات؛ دفتر/حجوزات/تسعير/عملات/استحقاقات/أبعاد تكلفة منفصلة). إعادة هيكلتهما تأتي من تصميم القوالب (Hub/List/Detail) في المراحل 3/6 لا من تقطيع آلي.
- **`MainAppScreen.kt` (1,297):** أي تقليص حقيقي يأتي تلقائياً من تنفيذ قشرة التنقل (المرحلة 4) — النمط حُسم (تجميد 2026-12-07: الأنماط الثلاثة المعتمدة)؛ لا يُفكك قبل بدء تنفيذها.

## 9. ربط الخريطة بمراحل المواصفة (§16)

| المرحلة | الملفات/الأسطح المتأثرة الأساسية |
|---|---|
| 0 (هذه) | الوثائق فقط |
| 1 نماذج التنقل | نماذج مستقلة (mockups) — لا كود |
| 2 تثبيت IA | TopLevelDestinations + WorkspaceRoutes + DashboardScreen (توزيع المراكز) + MainAppScreen |
| 3 أساسيات التصميم واللغة | ui/theme (Tokens/Type) + بدء استخراج النصوص وفق موجات الجرد اللغوي |
| 4 القشرة والتنقل | MainAppScreen + TopLevelDestinations + NavigationShellTest + مصفوفات Roborazzi للقشرة |
| 5 المحادثة | عنقود المحادثة كاملاً (§3) |
| 6 المشاريع/التنفيذ/المجالات | ProjectsScreen، TasksScreen، ExecutionDetailScreen، ProviderServiceManagerScreen، KnowledgeScreen، FilesScreen، GovernanceScreen، BudgetScreen، RadarScreen، ExtensionsScreen، DecisionScreen، Explorer |
| 7 الإعدادات والتنبيهات | SettingsScreen + قنوات الرسائل عبر الشاشات + مصفوفة اللقطات الختامية |

## 10. خلاصة

التعقيد الحالي **مُدار بملكية واضحة ومثبت باختبارات** (من نتائج مسار ADR-6)؛ لا يوجد «كود واجهة بلا مالك». الفجوتان الحقيقيتان: (أ) حجم عنقود المحادثة يجعل أي معيار مساحة في مقارنة التنقل يمر عبره؛ (ب) التجميع الكثيف في MainAppScreen يعني أن المرحلة 4 (القشرة) هي نقطة اللمس المركزية — وحوكمة النمط حُسمت بتجميد 2026-12-07 (الأنماط الثلاثة المعتمدة، والافتراضي الموصى به Adaptive — القرار D-14)، فالمتبقي قبل التنفيذ حسم الوجهات (الجزء المتبقي من OD-01) وسياسة الرجوع (OD-07).
