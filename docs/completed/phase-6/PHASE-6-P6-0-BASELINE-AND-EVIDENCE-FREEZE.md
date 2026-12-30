# Phase 6 — P6-0 Baseline & Evidence Freeze

**التاريخ:** 2026-12-29 — **الحالة:** GATE PASSED (أُعد هذا التقرير قبل أي تعديل كود)
**العقد:** `docs/completed/phase-6/PHASE-6-CORE-INTERACTION-AND-ECONOMIC-WORKSPACE-V1.md` (V1.0)
**أمر التنفيذ:** أمر مباشر من المالك، معتمد — `Execution Status: AUTHORIZED`

---

## 1. خط الأساس المثبت (Baseline)

| البند | القيمة |
|---|---|
| الفرع | `feat/phase-6-core-interaction-economic-workspace` (جديد، من `main`) |
| **Base SHA** | `f2f1b284b6d3cfae16c4770aa9240566af037eed` |
| خط أساس دراسة العقد | `78361df` (PR #13 merge) |
| الفرق بين الاثنين | `f2f1b28` فقط: رفع ملف عقد Phase 6 نفسه (`Add files via upload`) — لا كود |
| تاريخ main المتحقق | `git log origin/main` = `f2f1b28` ← `78361df` (merge PR #13) ← Phase 5B series |
| بوابة Android بعد الدمج (مرجعية) | PASS — Run `52539145461` (مذكورة في العقد §1.1) |
| بوابة Device E2E بعد الدمج (مرجعية) | PASS — Run `52539145164` |

**قرار الفروقات:** لا يوجد انحراف عن خط الأساس المذكور في العقد. الـ SHA الوحيد الإضافي هو رفع وثيقة العقد نفسها. التنفيذ يبدأ من `f2f1b28`.

**تحقق الترجمة المحلي على خط الأساس:** `:app:compileDebugKotlin` — BUILD SUCCESSFUL (بعد إعادة بناء toolchain البيئة، انظر §7).

---

## 2. جرد خريطة المسارات (Route Map)

### 2.1 الوجهات العليا الخمس (لا تتغير)

`presentation/ui/navigation/TopLevelDestinations.kt`:

| # | route | id | أيقونة | labelRes | tag |
|---|---|---|---|---|---|
| 1 | `HOME` | `home` | Home | `nav_home` | `nav_tab_home` |
| 2 | `STUDIO` | `studio` | Chat | `nav_chat` | `nav_tab_chat` |
| 3 | `PROJECTS` | `projects` | FolderOpen | `nav_projects` | `nav_tab_projects` |
| 4 | `ACTIVITY` | `activity` | NotificationsActive | `nav_activity` | `nav_tab_activity` |
| 5 | `MORE` | `more` | MoreHoriz | `nav_more` | `nav_tab_more` |

- عرض الأنماط: `resolveShellLayout()` في `NavigationShellLayout.kt` (Bottom/Side/Adaptive) — عتبات `<600` compact / `600–839` medium / `≥840` expanded.
- عقد المكدس: `WorkspaceNavigationCoordinator` — `[home, parentTab?, secondary...]`، بحد وجهة عليا واحدة غير home، والاستثناء الموثق الوحيد `openSessionFromSecondary`. التعاقد مثبت بـ `NavigationShellTest` (NAV-01..13) و`NavigationModes*Test` وdevice suites.
- `WorkspaceRoutes` يحوي: `EXPLORER, KNOWLEDGE, FILES, PROVIDERS, TASKS, DECISION, RADAR, GOVERNANCE, EXTENSIONS, SETTINGS, BUDGET("budget"), HEALTH, EXECUTION_DETAIL, ARTIFACTS` — كلها secondary ما عدا الخمس العليا.

### 2.2 More الحالي (DashboardScreen) — 3 مجموعات، 11 مدخلاً

| المجموعة | المداخل (route) |
|---|---|
| مساحة العمل | Explorer, Knowledge, Files, Tasks |
| الذكاء | Providers, Decision, Radar |
| الحوكمة والنظام | Governance, Extensions, **Health**, Settings |

- **Budget غير موجود** في أي بطاقة رغم أن `WorkspaceRoutes.BUDGET` مسجل في NavHost (`MainAppScreen.kt:1405`) مع `BudgetScreen` + `BudgetViewModel` كاملين. المدخل الوحيد له اليوم: deep-link من Settings.
- **Health** موجود كوداً (`DashboardScreen.kt:188`) لكنه **غير مثبت** في `MoreGroupsTest` (لا في فحص العرض ولا في فحص التوجيه — 10 مسارات فقط من 11). ⟸ P6-R06 مؤكد.

### 2.3 اختبار المسارات القائم

`MoreGroupsTest` (Robolectric, RTL مثبت): 3 اختبارات — عرض المجموعات الثلاث بمداخله في 411dp و320dp، وتوجيه 10 نقرات إلى وجهاتها. لا يغطي Health ولا Budget ولا أي اختصار Activity.

---

## 3. جرد سلسلة IME و Insets (مصدر قياس واحد)

### 3.1 الحقيقة المعمارية المثبتة

| الحلقة | الحالة (بالدليل) |
|---|---|
| `AndroidManifest.xml:88` | `android:windowSoftInputMode="adjustNothing"` مع تعليق هندسي كامل (round 4): adjustResize كان "double-booker" — النافذة panned والcomposer padded أيضاً فوق IME بارتفاع كامل. adjustNothing: سلوك مفروض في API 35+، وفي API 24–34 يزعج resize contributor. |
| `configChanges` | `keyboard\|keyboardHidden\|navigation` — لا relaunch عند ظهور لوحة مفاتيح مادية. |
| Edge-to-edge | `enableEdgeToEdge()` في `MainActivity.kt:386` (كوداً، لا manifest). |
| Scaffold | `contentWindowInsets = WindowInsets(0,0,0,0)` (مثبت على صفر) + `statusBars` مستهلك مرة واحدة على modifier الـ Scaffold (`MainAppScreen.kt:627`). |
| المحتوى | `.padding(innerPadding).consumeWindowInsets(innerPadding)` — أحفاد الـ imePadding يقتصّون ما استُهلك. |
| **imePadding الوحيد** | `ChatComposer.kt:137` — لا يوجد أي `imePadding()` آخر في الكود كله (تحقق grep). |
| الشريط السفلي | يختفي عبر البوابة النقية `shouldShowBottomNavigationBar` (insets متحركة، ليس flip ثنائي) — مثبت بـ `BottomBarImeGatingTest` (8 اختبارات). |
| ChatComposer keyboard actions | **لا يوجد `imeAction`/`keyboardOptions` أصلاً** — الحقل متعدد الأسطر (maxLines=5, heightIn 56..168dp). Ctrl+Enter=إرسال (نص غير فارغ، ليس تنفيذاً)، Escape=إلغاء التنفيذ أثناءه فقط، Enter العادي غير ملتقط (سطر جديد). |
| BringIntoView | **لا يستخدم في أي مكان** (grep = 0). |
| BudgetScreen | **لا imePadding ولا معالجة insets ولا focus** — LazyColumn داخل قشرة الـ Scaffold فقط. ⟸ P6-R04 مؤكد. |

### 3.2 تناقض وثائقي حاسم — P6-R07

- `docs/CHAT-FINAL-CLOSURE.md:242`: "the window declares `adjustResize`" — **وثيقة قديمة مخالفة للكود**.
- الحقيقة: `adjustNothing` (manifest:88) بقرار هندسي موثق داخل الملف نفسه بعد إصلاح عيب فعلي على جهاز حقيقي.
- **قرار P6:** يبقى `adjustNothing` (هو الحالة الهندسية المثبتة، وتغييره يتعارض مع §8.6 التي تمنع التغيير إلا بدليل)، وتُصحح الوثيقة (P6-5). إثبات السلوك الفعلي على emulator API 34 ضمن مصفوفة Device E2E.

### 3.3 تناقض عقد الحد الأدنى لعرض المحادثة — اكتشاف جديد (P6-D01)

- `docs/CHAT-FINAL-CLOSURE.md:115`: "guaranteed usable chat column (≥ `CHAT_MIN_WIDTH_DP` = **420dp**)".
- الكود `ChatCapabilities.kt:587`: `const val CHAT_MIN_WIDTH_DP = 360` — انحرف عن العقد الموثق (أُدخل في commit `3adc861` "close backend scope and presentation residuals" بقيمة 360 مع تعليق يبرر 360).
- عقد Phase 6 (§5.4/§12.2) يلزم 420dp.
- **قرار P6:** استعادة 420dp (الحل الأقل تغييراً: سطر واحد يعيد الكود إلى عقده الموثق)، مع تحديث اختبارات العرض الحدية التي تعدّ قيماً رقمية (ستُحدّث بوصفها تثبيتاً للعقد، لا حذفاً لها — انظر §6).

### 3.4 خلط مصادر القياس (ملاحظة تصميم للـ P6-3)

- القشرة تقيس `BoxWithConstraints` (`MainAppScreen.kt:486-489`) — صحيح.
- **لكن** `StudioScreen.kt:120` يستخرج widthClass من `LocalConfiguration.current.screenWidthDp` — يخالف مبدأ §8.2 (القياس من قيود Compose الفعلية). سيُعالج في P6-3 بتمرير القياس المقيد.

### 3.5 ميزانية الارتفاع الثابتة الحالية (Studio) — قبل أي تعديل

| الطبقة | التقدير الثابت |
|---|---|
| WorkspaceTopBar (TopAppBar بسطرين داخل title) | 64dp |
| ChatHeader: صف الهوية (IconButton 48dp) + صف chips (~30dp) + paddings | ~84–96dp (+~20dp أثناء التنفيذ) |
| **الإجمالي فوق المحادثة** | **~148–160dp** — البطلان المتراكمان موضوع P6-R03 |

المقاسات أعلاه من specs الرموز الثابتة؛ القياس الفعلي قبل/بعد على الجهاز واجب في P6-3/P6-5 (§16 من العقد) وسيوثق بمصفوفة device.

---

## 4. تدفق البيانات الاقتصادي — الاستخراج والتحقق

### 4.1 مالكو مصادر الحقيقة (مطابقة §7.1 من العقد)

| المجال | المالك المثبت بالكود |
|---|---|
| Provider/Service/Config/Resource lifecycle + health | `ProviderControlPlaneService` (عبر `ProvidersViewModel`) |
| Price records + versions + provenance | `PricingManagementService` + `PricingCatalogService` |
| Resolution precedence (MODEL > SERVICE > PROVIDER) | `EconomicGovernanceService.resolvePricing` |
| إسقاط اقتصاد النموذج | `ModelEconomicsProjectionService` (يستهلك resolvePricing نفسها) |
| Authority + periods + balance equation | `BudgetPolicyManagementService` + `BudgetDashboardService` |
| Ledger/Holds/Settlement | `BudgetLedgerService` + `HoldSettlementService` عبر DAOs |
| Actual-cost attribution ledger | `cost_ledger_entries` (FIW Stage 3) عبر `CostLedgerEntryDao` |
| Calculated-cost (pricing chain) | `cost_calculation*` عبر `CostBreakdownService` → `BudgetDashboardDao.costByProviderFlow()` |

### 4.2 إعادة إنتاج P6-R01 من SQL والكيانات (P0 — مانع القبول)

الاستعلام الحالي (`Stage4Daos.kt:469–482`):

```sql
SELECT pp.provider_id, COUNT(DISTINCT c.cost_calculation_id), COALESCE(SUM(l.final_amount_micro_units),0)
FROM cost_calculation_line l
JOIN cost_calculation c ON c.cost_calculation_id = l.cost_calculation_id
JOIN pricing_profile_version v ON v.pricing_profile_version_id = c.pricing_profile_version_id
JOIN pricing_profile pp ON pp.pricing_profile_id = v.pricing_profile_id
GROUP BY pp.provider_id ORDER BY calculatedCostMicroUnits DESC
```

**التأكيد من المصدر:**
1. لا شرط Workspace — تجميع عابر للمساحات (تحقق مباشر).
2. لا تجميع حسب العملة رغم أن `cost_calculation_line.currency` موجود لكل سطر (Stage2Entities.kt:473+) — **خلط عملات فعلي** (P6-R02 نفس الاستعلام).
3. `ProviderCostRow(providerId, calculationCount, calculatedCostMicroUnits)` — لا scope ولا currency ولا coverage.
4. العرض يستهلكه في `BudgetScreen.ProviderCostCard` بمقياس عملة زائف `budget_micro_unit` — يكسر §7.4 (Scope/Currency/Kind/Coverage/Provenance).

**إمكانية الإسناد (attribution) — الحقيقة الكاملة:**
- `cost_calculation.calculation_scope_id` (deferred FK إلى `scope_descriptor`) **يُكتب دائماً NULL** — الكاتب الوحيد `CostBreakdownService.kt:144,189` (`calculationScopeId = null`) — أي أن سلسلة CALCULATED-cost **لا تحمل أي إسناد workspace اليوم**.
- `usage_record` لا يحمل workspace. إسناد workspace مثبت موجود فقط في `cost_ledger_entries.workspaceId` (فيزيائياً بالصف، كتبه مسار FIW) — وهذا هو **مصدر الإسناد المثبت** الوحيد.
- `CostLedgerEntryDao` يملك أصلاً استعلامات العينة الصحيحة: `costByModelFlow(ws)` / `costByAgentFlow(ws)` / `costByTaskFlow(ws)` — محددة النطاق بـ workspace، مجمّعة بـ (dimKey, currency)، تفصل ACTUAL/ESTIMATED، تعدّ UNKNOWN ولا تجمعه، وتخفي الصفوف ذات البعد NULL بدل اختلاق مجموعات وهمية.

**قرار الإغلاق (تنفيذ P6-4):** استعلام `costByProvider` جديد على `cost_ledger_entries` بنفس عقد العينة الموجودة (workspace-scoped + currency-grouped + actual/estimated separated + unknown counted + coverage visible)؛ واستعلام CALCULATED الحالي إما أن يُصحح إلى تجميع (provider, currency) مع بيان التغطية كتقرير Global موسوم، أو يُحجب عرضه — الترجيح النهائي في P6-1. لا تجميع عبر عملات، ولا عرض غير منسوب كأنه نطاق Workspace.

### 4.3 P6-R09 — Cached Input Pricing (مؤكد)

`BudgetScreen.kt:249` يمرر `cachedInputPricePerMillionText = null` دائماً بينما `BudgetViewModel.savePricing` (line 542-568) يحلل الحقل كاملاً ويملك مفتاح الخطأ `budget_vm_label_cached_price`، و`PricingManagementService.UserPricingRequest` يقبل `cachedInputPriceMicroPerMillion`. الخدمة جاهزة؛ الشاشة لا تعرض الحقل.

### 4.4 P6-R08 — النصوص العربية من طبقة الخدمة (مؤكد)

`ModelEconomicsProjectionService` يُصاغ في طبقة التطبيق نصوصاً عربية جاهزة:
- `pricingLine` (سطران صياغة كاملة، line 100–104)
- `entitlementLines` (line 120–122) + `entitlementTypeLabel` بالعربية (163–171)
- `rateLimitLine` (line 138–142) + `moneyLabel` «غير معلن» (156–161)

يستهلكها `ChatSheets.modelEconomicsSubline` مباشرة. مخالف لـ D-16/§9.5. الحل: بطاقة typed (قيم رقمية + عملة + كود حالة + رموز protocol) والصياغة في العرض بموارد مترجمة.

### 4.5 الحسابات المالية الحالية في Budget (أساس الاقتصاد الصادق)

- فصل العملة: استعلامات dimensions تُجمّع بـ (dim, currency) — صحيح.
- المعادلة: `available = limit + ΣPOSTED − Σremaining_holds` (PeriodBalanceRow.availableMicroUnits).
- Utilization: NaN عند zero-limit مع رسالة صادقة (`budget_utilization_no_limit`) — لا قسمة على صفر.
- Authority: أربع حالات حقيقية (MODERN_ACCOUNTING / MODERN_PERIOD_ENDED / LEGACY_ALLOCATION / NONE) معاملة بأمانة في AuthorityCard.
- Ledger/holds/Holds lifecycle/entry types — ملصقة حالة صادقة، append-only، لا أزرار تعديل/حذف.
- إدخال FX بالepoch-ms خام (`budget_fx_from_epoch_label`) والعناوين كذلك — مخالف لـ §6.5 (لا تجعل epoch milliseconds حقلاً للمستخدم) — يعالج في P6-4.

---

## 5. عيوب مؤكدة / غير مؤكدة (مطابقة §1.4 و§10 من العقد)

| ID | Priority | الحالة | الدليل |
|---|---|---|---|
| P6-R01 | P0 | **مؤكد** | §4.2 أعلاه — استعلام غير محدد النطاق/العملة + UI يستهلكه |
| P6-R02 | P0 | **مؤكد** | نفس الاستعلام (SUM عبر عملات) + `ProviderCostCard` يعرض بعملة زائفة واحدة |
| P6-R03 | P1 | **مؤكد** | WorkspaceTopBar (64dp) + ChatHeader (~84-96dp) مكدّسان — §3.5 |
| P6-R04 | P1 | **مؤكد** | BudgetScreen: لا insets/focus/BringIntoView (§3.1) |
| P6-R05 | P1 | **مؤكد** | لا مسار Providers↔Budget إطلاقاً: `ProviderServiceManagerScreen` لا يستقبل onNavigate أصلاً (`MainAppScreen.kt:1309-1313`)، ولا يوجد تمرير هوية typed |
| P6-R06 | P1 | **مؤكد** | `MoreGroupsTest` لا يغطي Health (ولا Budget) — §2.3 |
| P6-R07 | P1 | **مؤكد** | `CHAT-FINAL-CLOSURE.md:242` يقول adjustResize؛ manifest:88 يقول adjustNothing — §3.2 |
| P6-R08 | P2 | **مؤكد** | §4.4 — سلاسل عربية مصاغة من service layer |
| P6-R09 | P2 | **مؤكد** | §4.3 — cachedInput null رغم دعم VM كامل |
| P6-R10 | P2 | **مؤكد** | BudgetScreen = LazyColumn واحد بـ 11 قسماً مختلطاً (عرض + محررات + دفتر) |
| **P6-D01 (جديد)** | P1 | **مؤكد** | CHAT_MIN_WIDTH_DP = 360 بالكود مقابل 420 بالعقد الموثق والعقد الحالي — §3.3 |

**غير مؤكد / مطلوب دليل جهاز:** سلوك IME الفعلي على API 24–34 مع adjustNothing (سيُقاس في مصفوفة Device E2E — P6-3/P6-5)؛ floating/split keyboard (NOT RUN إذا لم يتوفر على جهاز الاختبار)؛ TalkBack UX (الفحص الكامل خارج نطاق الديون القديمة، لكن الأسطح الجديدة تخضع للفحص الأساسي).

---

## 6. الاختبارات المتأثرة (خريطة الصيانة)

- `MoreGroupsTest` — يُحدّث لخمسة مراكز + 13 مساراً (إضافة Health وBudget وActivity shortcut): **توسيع، ليس حذفاً**.
- `ChatCapabilityPolicyTest` — يقرأ الثابت `CHAT_MIN_WIDTH_DP` في أغلب الفحوصات (يتكيف تلقائياً)؛ الفحوص ذات العرض الرقمي الثابت التي تحدد pane-existence عند عتبات معينة ستُراجع وتُحدّث إلى العقد (420).
- `BottomBarImeGatingTest`, `NavigationShellTest`, `ChatInputAcceptanceTest`, `Budget*Test`, `ModelEconomicsProjectionServiceTest`, `BudgetDashboardServiceTest` — كلها موجودة وستُبنى عليها. لا يُحذف أي اختبار يكشف فشلاً؛ يُصحح مصدر الفشل أو يُحدّث الاختبار بقرار موثق.
- Device suites القائمة (9 ملفات androidTest) لا تشمل IME — سيضاف Device E2E للوحة المفاتيح في P6-3.

---

## 7. سجل بيئة التنفيذ (Evidence)

- Sandbox أُعيد تدويره بين المراحل: `/tmp/gradle-home` (cache) وcredentials git كانت قد مُسحت — أعيد بناء toolchain من `work/env/jdk` + `work/env/android-sdk` الدائمين.
- **إصلاح بيئي جديد (خارج الكود):** Maven Central يفرض 429 على IP البيئة، وGoogle Central Mirror أُدخل الآن في `pluginManagement` أيضاً (init script في GRADLE_USER_HOME، لا يمس المستودع): تحقق `org.jetbrains.kotlin.plugin.compose:2.2.10` POM — repo1 = HTTP 429، mirror = HTTP 200.
- تحقق خط الأساس: `:app:compileDebugKotlin` — **BUILD SUCCESSFUL in 3m 14s** على `f2f1b28` نظيف.

---

## 8. قرار البوابة

P6-0 مكتمل: كل مسار مُسجل بمالكه، مصادر الحقيقة الاقتصادية مستخرجة، P6-R01 أعيد إنتاجه من SQL والكيانات لا من وصف سابق، العيوب العشرة كلها مؤكدة بالدليل + عيب اكتشاف جديد (P6-D01)، والقياسات الثابتة للهيدر موثقة بانتظار قياس الجهاز.

**التالي:** P6-1 — Design Blueprint & IA Ratification وفق التصور المعتمد في أمر المالك (التصورات في §4–§8 من العقد معتمدة بقرار المالك المسبق الصريح؛ لا قرار منتج جديد يُفتح).

---
*بوابة P6-0 — أدلة قابلة للمراجعة من كود `f2f1b28` مباشرة.*
