# Phase 6 — P6-1 Design Blueprint & IA Ratification

**التاريخ:** 2026-12-29 — **الحالة:** GATE PASSED
**الاعتماد:** تصورات العقد §4–§8 معتمدة بقرار المالك المباشر (بند 1–4 من أمر التنفيذ + §3 "لا تستخدم مرحلة التصميم ذريعة لإيقاف العمل"). هذا المستند يحوّلها إلى قرارات تنفيذ قابلة للاختبار دون فتح أي قرار منتج جديد.

---

## A. P6-IA — مخطط المراكز الخمسة (DashboardScreen)

### A.1 الخريطة النهائية (13 صفاً = 12 وظيفة + اختصار Activity)

| # | المركز | المداخل (route) | الأيقونة | tag |
|---|---|---|---|---|
| H1 | المعرفة والملفات | `EXPLORER` | Explore | `more_tab_explorer` |
| | | `KNOWLEDGE` | MenuBook | `more_tab_knowledge` |
| | | `FILES` | InsertDriveFile (Automirrored) | `more_tab_files` |
| H2 | الذكاء والموارد | `PROVIDERS` | Dns | `more_tab_providers` |
| | | `DECISION` | AutoAwesome | `more_tab_decision` |
| | | `RADAR` | Radar | `more_tab_radar` |
| | | `EXTENSIONS` | Extension | `more_tab_extensions` |
| H3 | الحوكمة والاستخدام | `GOVERNANCE` | Verified | `more_tab_governance` |
| | | `BUDGET` (مدخل جديد بroute قائم) | Savings | `more_tab_budget` |
| | | `TASKS` | AccountTree | `more_tab_tasks` |
| H4 | المراقبة والنظام | `HEALTH` | Healing | `more_tab_health` |
| | | `ACTIVITY` (اختصار للوجهة العليا القائمة) | NotificationsActive | `more_tab_activity_shortcut` |
| H5 | إعدادات التطبيق | `SETTINGS` | Settings | `more_tab_settings` |

**ثوابت محققة:** routes الهوية كما هي؛ لا وجهة سادسة؛ Activity عبر `navCoordinator.navigate("activity")` فيتفرع إلى `navigateToTopLevel` (tab switch بحفظ/استرجاع الحالة — لا نسخة شاشة ولا تكرار مكدس)؛ Budget بroute `"budget"` القائم.

### A.2 الشكل

- رأس الصفحة: `more_title` + وصف وظيفي قصير جديد (`more_subtitle`) — لا إعادة عرض لسياق Workspace (القشرة تملكه).
- شريط إحصاءات المزودين الحالي يبقى (evidence-derived، مالكه ProvidersViewModel).
- بحث محلي فوق الأقسام: يفلتر أسماء/أوصاف المداخل فقط (client-side، لا backend).
- لكل مركز: GroupHeader (أيقونة + عنوان + hint + عدد المداخل الفعلي من القائمة نفسها).
- المداخل صفوف كاملة العرض (compact)؛ عمودان في medium/expanded عندما يتسع النص (`GridCells.Adaptive(220.dp)` بدل بطاقات 160dp/150dp-height): صف = أيقونة 40dp + عنوان + وصف سطري + chevron؛ ارتفاع الصف ≥48dp.
- 320dp: رؤوس الأقسام span الصف الكامل (كما اليوم) — يثبت بالاختبار.
- أيقونة Activity = نفس أيقونة الوجهة (اتساق الهوية، وهو اختصار معلن لا مدخل مستقل).

### A.3 تغطية الاختبار (§12.1)

`MoreGroupsTest` يوسَّع: عناوين المراكز الخمسة + 13 مساراً بنقرات حقيقية (Health وBudget وActivity قطعاً) + 320dp عمود واحد + search (فلترة حقيقية + تفريغ). Roborazzi shell matrix يستلم الصورة الجديدة تلقائياً.

---

## B. P6-STUDIO — الهيدر الموحد وFocus Mode

### B.1 القرار المعماري

- في `MainAppScreen`: عندما تكون الوجهة الحالية `STUDIO`، خانة `topBar` تُفرَّغ (لا WorkspaceTopBar) — القشرة تبقى مالكة statusBars padding على مستوى Scaffold (لا يكسر edge-to-edge).
- Studio يعرض **UnifiedStudioHeader** داخل عمود المحادثة (أعلى ChatWorkspace): وحدة واحدة بلا شريطين.
- **لا نسخة ثانية من switcher**: قائمة تبديل Workspace تُستخرج من `WorkspaceTopBar` إلى `components/WorkspaceSwitcherMenu.kt` واحد يستضيفه الهيدر الموحد وWorkspaceTopBar معاً.
- التمرير: `MainAppScreen` يمرر `StudioShellContext` (name/id/allWorkspaces/switch/create/settings-route/drawer-recall/panel-recall/status counts) value+lambda إلى `StudioScreen` → `ChatWorkspace` → الهيدر (§9.1: لا مشاركة VM).

### B.2 الوضع العادي (سطران ≈ 88dp بدل 148–160dp)

```
[≡ recall?] [Workspace ▾] [Project › Session………] [chip حالة] [⚙] [▦?] [＋]
[ (chip نموذج/وكيل) ] [ (chip سياسات) ]                    [⟳ تنفيذ…]
```
- السطر 1: switcher + breadcrumb المشروع/الجلسة (weight، ellipsis) + StatusChip + إعدادات التطبيق + Sessions browser (فقط حيث السياق sheet) + New session.
- السطر 2: chip السياق (MODE/MODEL أو AGENT) + chip السياسات (network • autonomy) — كما في ChatHeader الحالي.
- مؤشر التنفيذ الحي يلتحق بنهاية السطر المتاح.

### B.3 Compact Focus Mode (سطر واحد ≈ 48dp)

المُطلق: `imeVisible OR chatColumnHeight < 480dp` — resolver نقي `StudioHeaderPolicy.modeFor(imeBottomPx, columnHeightDp)` قابل للاختبار الوحدوي؛ الأدلة الرقمية تحسمها مصفوفة الجهاز (P6-3) وتوثق في التقرير.

```
[≡ recall?] [Workspace ▾] [Session…] [◎ سياق] [✦ سياسات] [⟳]
```
- chips الملصقات تنكمش إلى زري أيقونة (نفس الأوراق: context sheet وsettings sheet — لا وظيفة تحذف).
- StatusChip وεجراءات ثانوية تختفي وتعود عند إغلاق IME دون فقد scroll/draft/session.

### B.4 عقد الكيبورد للمحادثة (§5.7)

- `imeAction = ImeAction.Send` مع `KeyboardActions(onSend = { if (valid) onSend() })` — الإرسال من زر الـ IME فقط عند صلاحية النص.
- Ctrl+Enter = إرسال (قائم)، Enter العادي = سطر جديد (قائم)، Escape = إلغاء تنفيذ جارٍ فقط (قائم) — لا تغيير.
- السلوك الموثق: سطر جديد من soft IME عبر مفتاح الـ IME نفسه حيث يوفره، ومن hardware Enter/لصق دائماً. يُقاس فعلياً على الجهاز ويوثق في مصفوفة IME.

### B.5 هندسة العرض

- `CHAT_MIN_WIDTH_DP` تعود 420dp (عقد CHAT-FINAL-CLOSURE §7 — انحراف الكود موثق في P6-0 §3.3).
- `widthClass` للـ chat يقاس من قيود `BoxWithConstraints` في `StudioScreen` (إسقاط `LocalConfiguration.screenWidthDp` — §8.2).
- أولوية اللوحات وأولوية الإسقاط كما هي (Artifact → Context → Sessions → sheet) — لا تغيير على resolver موجود سوى قيمة الحد.

---

## C. P6-BUDGET — Economic Control Center

### C.1 الهيكل (route واحد، مالك واحد، خمس تبويبات)

`BudgetScreen` يصبح: ScopeStrip + `ScrollableTabRow` (5 تبويبات) + محتوى التبويب. medium/expanded: نفس التبويبات مع أعمدة أوسع (§6.8) — دون لوحة ثالثة تخنق المحتوى.

| التبويب | المحتوى | المصدر |
|---|---|---|
| Overview | Authority (4 حالات) + معادلة الرصيد + Utilization + periods المصغرة + إشعارات قابلة للتصرف | state + periodBalances |
| Providers & Models | بطاقات وحدة Provider/Service/Resource: هوية + حالة السعر (precedence + provenance + window) + استحقاقات + حدود استخدام + **تكلفة فعلية منسوبة (لكل عملة، مع تغطية)** + روابط | NEW scoped actual-cost flow + pricingEntries + entitlements |
| Policy | ملخص السياسة الحالية + محرر مستقل (sheet) بتواريخ مفهومة + توقع أثر التغيير + تأكيد صريح | policyManagement |
| Pricing & Commitments | محرر أسعار (sheet، مع **حقل Cached Input** — P6-R09) + قائمة الأدلة + محرر FX (تواريخ مفهومة) + محرر الاستحقاقات | pricingManagement + fxRuleManagement + entitlementManagement |
| Ledger | اختيار الفترة + قيود append-only (POSTED/DRAFT/…) + Holds بحالاتها + **تكلفة محسوبة عالمية موسومة (لكل عملة، غير منسوبة لمساحة)** | ledgerEntries + holds + global calculated cost |

### C.2 المحررات (§6.8 Compact)

كل محرر = ModalBottomSheet بfull height: `windowInsets = WindowInsets(0)` + `Column(Modifier.imePadding().navigationBarsPadding())` محتواه: عنوان + `LazyColumn(weight 1f)` للحقول + صف الأزرار **ثابت أسفل** (فوق IME). المالك الوحيد لـ imePadding في شاشة Budget (لا imePadding أب+ابن). التركيز بين الحقول: `ImeAction.Next/Done` + KeyboardActions عبر FocusManager. الأحقاد تاريخية (FX/entitlement/period) إدخال `yyyy-MM-dd` + معاينة منسقة + خطأ تحقق مرئي؛ التحويل إلى epoch في طبقة العرض (display helpers)، والـ VM يبقى يملك الدلالة (ordering/validation).

### C.3 إغلاق P6-R01/R02 (P0)

1. **استعلام جديد** `CostLedgerEntryDao.costByProviderFlow(workspaceId)`: على `cost_ledger_entries` (مصدر الإسناد المثبت) بنمط costByModel/Agent/Task حرفياً: `WHERE workspaceId = :ws AND providerId IS NOT NULL GROUP BY providerId, currency` + actual/estimated منفصلان + unknown محسوب + tokens.
2. **الاستعلام العالمي القائم** يصحح: `GROUP BY provider_id, currency` (سطر واحد) و`ProviderCostRow` يكسب `currency` — ويُعرض **فقط** كتقرير عالمي موسوم في تبويب Ledger («غير منسوب لمساحة عمل») — لا يظهر إطلاقاً كإجمالي Workspace.
3. `BudgetViewModel`: `costByProvider` الحالي يستبدل بـ `workspaceCostByProvider` (scoped) + `globalCalculatedCostByProvider` (موسوم). تبديل Workspace يعيد نطاق كليهما (flatMapLatest الحالي) ويصفّي provider focus.

### C.4 صحة العرض المالي (§7.4)

كل مقياس تكلفة في UI يعرض: العملة صراحة (مجموعة لكل عملة)، النوع (ACTUAL/ESTIMATED/CALCULATED)، التغطية (known/unknown counts)، والنطاق (هذه المساحة/عالمي). UNKNOWN يظهر كحالة، Local لا يظهر Free (نص `chat_sheets_econ_local` يبقى وصف نشر لا سعراً؛ البطاقة تعرض السعر UNKNOWN حتى لو المحلي).

---

## D. P6-LINK — الجسر الموحد typed

### D.1 مسار Budget يكسب args اختيارية typed

`WorkspaceRoutes`:
```kotlin
const val BUDGET = "budget"
const val BUDGET_PATTERN = "budget?tab={tab}&providerId={providerId}&serviceId={serviceId}&resourceId={resourceId}&modelId={modelId}"
enum class BudgetTab { OVERVIEW, PROVIDERS, POLICY, PRICING, LEDGER }
fun budget(tab: BudgetTab? = null, providerId: String? = null, serviceId: String? = null, resourceId: String? = null, modelId: String? = null): String
```
- `composable(BUDGET_PATTERN)` بargs اختيارية nullable defaults — `navigate("budget")` القائم يطابق كما هو (كل الاستدعاءات الحالية لا تتكسر).
- `BudgetViewModel.onDeepLink(tab, providerId, …)`: يضبط التبويب + فلتر المورد؛ يعاد تصفيته عند تبديل Workspace (§9.4). البطاقة تقرأ بياناتها من مصادرها الحية — route args ليست تفويضاً.

### D.2 الاتجاهات الثلاثة

- **Providers → Budget:** `ProviderServiceManagerScreen` يكسب `onNavigate` + `focusResourceId` اختياري (route `providers?focusResourceId={focusResourceId}`); بطاقة المورد تكسب ActionChip «الاقتصاد والأسعار» → `budget(tab=PROVIDERS, providerId, serviceId, resourceId, modelId=offeringId)`. بطاقة مركّزة تظهر أعلى القائمة (LazyColumn scrollToItem + highlight) عند العودة.
- **Budget → Providers:** بطاقة الوحدة في التبويب تملك «فتح المورد» → `providers?focusResourceId=…`. هوية غير موجودة = تحذير الهوية المسجل في الخدمة (لا إنشاء مزود تلقائي).
- **Studio → Budget:** صف النموذج في picker يكسب زر «تفاصيل التكلفة» (لا يغيّر selection) → `budget(tab=PROVIDERS, providerId=…, serviceId=…, resourceId=…, modelId=offering)`. `modelEconomicsCards` يصبح typed (P6-R08): القيم رقمية/enum والصياغة في `modelEconomicsSubline` بموارد مترجمة.

### D.3 ملكيات محفوظة

لا حقن VMs متبادل؛ Budget يعرض الاقتصاد من مالكه، وlifecycle/health يبقىان في شاشة Providers (روابط متبادلة). precedence تحل مرة واحدة في `EconomicGovernanceService.resolvePricing` (لا نسخة في UI).

---

## E. P6-IME — سياسة المساحة الرأسية

| القرار | القيمة |
|---|---|
| windowSoftInputMode | **يبقى adjustNothing** (دليل P6-0 §3.2 — تعديله يُحظر إلا بدليل جهاز كامل يثبت خللاً؛ لا خللاً موثقاً) |
| مستهلك IME — Studio | ChatComposer وحده (كما هو) |
| مستهلك IME — Budget | Container المحرر المفتوح وحده (sheet) |
| Header mode | resolver نقي `modeFor(imeBottomPx, columnHeightDp)`: FOCUS إذا ime>0 أو height<480dp |
| التراجع | إغلاق IME يعيد الوضع العادي دون فقد scroll/draft/session/مكدس (device test) |
| Hardware keyboard | لا يعامل كIME ظاهرة — insets.ime = 0 → panes لا تسقط (تأكيد على الجهاز) |
| BringIntoView | الحقل المركز يجلب للمنطقة المرئية تلقائياً عبر سلوك TextField الافتراضي داخل نافذة imePadding المتقلصة؛ يتحقق على الجهاز (P6-3) |

---

## F. مصفوفة RTL/LTR والأحجام وIME (أساس اختبار P6-5)

- الأحجام: 320 / 411 / 700 / 840 / 1024dp (+ short-height 480/540dp).
- الاتجاهان: default = العربية RTL (as-is) + `en-` qualifiers لكل شاشة جديدة/معدلة.
- Light/Dark: كلاهما (لا HEX جديده؛ tokens فقط).
- IME: closed/open/closing على الجهاز (Studio + كل محرر Budget)؛ Hardware Enter/Ctrl+Enter/Escape/Tab.
- Roborazzi: More (الخمسة مراكز)، Studio (header normal/focus)، Budget (خمس تبويبات NONE/MODERN/PERIOD_ENDED) — AR+EN.

## G. خطة الاختبار المحدثة (ملخص لكل مرحلة)

P6-2: MoreGroupsTest (13 مساراً + بحث + 320dp) — Roborazzi shell.
P6-3: StudioHeaderPolicyTest (resolver) — ChatCapabilityPolicyTest (420) — ChatInputAcceptanceTest (identity/فقد/استعادة) — device IME suite جديدة.
P6-4: DAO tests (scope/currency/coverage) — BudgetViewModelTest (deep link + rescope + FX dates) — BudgetScreen tabs/structure tests — bridge round-trip tests.
P6-5: مصفوفة §F كاملة + accessibility (labels/touch targets) + الأدلة على الجهاز.

---
**بوابة P6-1:** التصورات المعتمدة حُوّلت إلى قرارات ملزمة قابلة للاختبار أعلاه؛ لا قرار منتج جديد فُتح، وكل تعارض (420dp/adjustNothing/Global cost) حُسم بالدليل مع الحفاظ على العقد.
