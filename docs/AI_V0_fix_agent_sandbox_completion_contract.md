# AI‑V0 — عقد استكمال `fix/agent-sandbox`

**رقم الوثيقة:** AI-V0-SEC-SBX-02  
**الإصدار:** 1.0  
**التاريخ:** 31 ديسمبر 2026  
**المستودع:** `mualmahdy/ai-v0`  
**الفرع المستهدف:** `fix/agent-sandbox`  
**العلاقة:** استكمال عمل MCP Sandbox Runner وإضافة مسار إثبات جدوى Android Local Sandbox  
**الحالة:** عقد نطاق وتنفيذ؛ لا يُعد تصريحاً بدمج التغييرات إلى `main`.

---

## 1. الغرض والنتيجة المطلوبة

هذه الوثيقة تضبط استكمال العمل على `fix/agent-sandbox` بعد إضافة تشغيل `run_code` و`run_tests` عبر MCP Sandbox Runner، وربط الموافقات البشرية، وإصلاح دورة تنفيذ الأدوات، وإتاحة الطرفية من Studio.

المطلوب ليس إضافة زر طرفية أو جعل الأوامر تعمل فحسب. النتيجة المطلوبة هي **مسار تنفيذ يمكن تحديد حدوده الأمنية والتحقق منها وإيقافه ومراجعة مدخلاته ومخرجاته**، مع منع أي خادم MCP عادي من اكتساب صفة Sandbox لمجرد أنه يعلن عن أداة باسم `run_command`.

يتكون العمل من مسارين متكاملين، لكن لا يجوز خلط مستوى نضجهما:

1. **مسار الإكمال الإلزامي:** إغلاق ثغرات الثقة والملفات والموافقات والموارد والتسجيل في الـ External MCP Sandbox Runner الحالي، وجعله صالحاً للمراجعة والدمج.
2. **مسار Android Local Sandbox:** فحص مشاريع مفتوحة المصدر وبناء PoC محدود يثبت أو ينفي إمكانية تشغيل عامل محلي داخل Android isolated process. لا يُسمح بتسويق PoC على أنه Sandbox إنتاجي قبل اجتياز اختبارات القبول الأمنية المحددة أدناه.

يجب أن يظل AI‑V0 قادراً على استخدام External Runner للأعمال الثقيلة حتى بعد إضافة المسار المحلي. لا يُفترض أن Android Local Sandbox سيحل محل المشغّل الخارجي.

## 2. خط الأساس المثبت

تم التحقق من GitHub عند إعداد الوثيقة:

| البند | القيمة |
|---|---|
| الفرع | `fix/agent-sandbox` |
| Commit HEAD | `1e8e28f7e771d597aaa7d4e6796e0751ad9bb377` |
| Commit parent / أساس `main` وقت التحقق | `108403af4e18999edacad6e02d75b0a725edd898` |
| Pull Request | [#16](https://github.com/mualmahdy/ai-v0/pull/16) |
| حالة PR | Open / Not merged |
| تاريخ Commit HEAD | 2026-12-31 02:53:58 UTC |
| عنوان Commit | `fix(mcp)+feat(sandbox): agent run_code on the isolated runner, approvals, keyboard gap` |

يتضمن خط الأساس تغييرات تشمل:

- `McpSandboxRunnerAdapter` لتجهيز ملفات المشروع واستدعاء `run_code` و`run_tests` عبر MCP.
- زيادة جولات الأدوات إلى 8، وإعطاء أدوات البرمجة أولوية عند اختصار الأدوات المعروضة للنموذج.
- إظهار توقف الموافقة البشرية للمحادثة وإعادة المحاولة بعد الموافقة.
- اكتشاف خادم MCP يعلن عن أداة `run_command` واستخدامه كمرشح للمشغّل.
- جعل `AdmissionControlService` يعتبر توافر `externalIsolationAvailable` كافياً لتجاوز إنشاء جلسة Sandbox الداخلية.
- إتاحة الطرفية من Studio وإصلاح جزء من تداخل لوحة المفاتيح.

**قاعدة إلزامية:** قبل أول تعديل، على منفّذ العقد جلب أحدث `main` والفرع وPR، والتحقق من أن SHA أعلاه لا يزال هو HEAD وأن PR ما زال غير مدمج. إذا تغير أي منها، يوثق الفرق ويعيد بناء خط الأساس قبل العمل. لا يُسمح بالـ force-push أو إعادة كتابة تاريخ الفرع أو دمج PR دون أمر صريح.

## 3. المبادئ الحاكمة

1. **Security before capability:** إذا تعارضت سهولة التنفيذ مع العزل أو سلامة البيانات، تُرفض القدرة ولا يُخفّض مستوى الحماية بصمت.
2. **No name-based trust:** اسم أداة MCP أو نجاح `initialize` أو `tools/list` لا يثبت أن التنفيذ معزول.
3. **Default deny:** الملفات والشبكة والكتابة إلى المشروع غير مسموحة افتراضياً؛ تُفتح وفق سياسة محددة لكل تشغيل.
4. **Approval is scoped:** الموافقة مرتبطة بالتنفيذ المحدد ومحتواه وملفاته والوجهة وسياسة الشبكة، وليست موافقة عامة على اسم الأداة.
5. **No silent fallback:** عند غياب Runner موثوق أو فشل العزل، لا يُعاد تنفيذ الأمر داخل عملية التطبيق أو عبر MCP عادي.
6. **Evidence over claims:** لا تُقبل عبارة «الاختبارات ناجحة» بلا نتائج قابلة للفحص، ولا تُقبل إعدادات عزل غير مثبتة باختبارات فعلية.
7. **No fake isolation:** PRoot أو إخفاء المسارات أو اسم `sandbox` لا يساوي Linux namespaces أو Android process isolation.
8. **Preserve architecture:** إعادة استخدام `IsolatedExecutionRunnerPort` حيث يطابق الحاجة؛ لا تُنشأ دورة تنفيذ موازية داخل Compose أو ViewModel.
9. **Explicit capability reporting:** يجب أن يعرف النظام والمستخدم نوع المشغّل الفعلي ومكان التنفيذ والقدرات المتاحة وحدودها.
10. **No scope expansion without evidence:** لا تُنفذ توزيعة Linux كاملة أو بيئة سطح مكتب أو دعم كل لغات البرمجة لمجرد أنها ممكنة نظرياً.

## 4. نطاق العمل الإلزامي — المسار A: استكمال External MCP Sandbox Runner

### A1. إصلاح هوية المشغّل وثقة Sandbox — أولوية P0

**المشكلة:** المسار الحالي يبحث عن خادم MCP مفعّل وسليم ويعرض `run_command`، ثم يمكن اعتبار توافره دليلاً على العزل. هذا يسمح لخادم MCP عادي بتجاوز شرط `requiresSandbox` دون أن يثبت أنه يشغّل الأوامر داخل Bubblewrap أو عزل مكافئ.

**المطلوب:**

- فصل مفهوم `McpServer` العام عن مفهوم `TrustedSandboxRunner` صراحةً في نموذج البيانات والواجهات.
- لا يُصنّف أي MCP server تلقائياً كمشغّل Sandbox بسبب اسم أداة أو وصف أو استجابة handshake.
- تعريف `SandboxRunnerDescriptor` أو عقد مكافئ يتضمن على الأقل:
  - هوية المشغّل وإصداره وإصدار البروتوكول.
  - نوع التشغيل: محلي/بعيد، ومكان التنفيذ أو المضيف الذي سيستقبل الملفات.
  - Backend العزل المعلن وإصداره: مثلاً Bubblewrap أو Android isolated process أو WASM runtime.
  - سياسات الملفات والشبكة والموارد المدعومة فعلياً.
  - معرّف/بصمة هوية نقطة الاتصال عند الاقتضاء.
- لا تُعد بيانات التعريف التي يرسلها الخادم وحدها إثباتاً أمنياً. يجب أن يأتي اعتماد المشغّل من إعداد محلي موثوق وموافقة صريحة، مع فحص صحة Backend وإصداره وسياساته قبل السماح بالتنفيذ.
- في حالة المشغّل البعيد، اعرض للمستخدم بوضوح أن الملفات والكود ستُنقل إلى مضيف خارجي، ولا تصف عزل المضيف بأنه مثبت لدى AI‑V0 إلا بوجود آلية تحقق مستقلة ومراجعة لنشر ذلك المضيف.
- `AdmissionControlService` لا يتجاوز sandbox admission إلا عند وجود اعتماد صالح ومحدد للمشغّل ولنوع المهمة والسياسة المطلوبة. لا تستخدم `externalIsolationAvailable()` كـ Boolean عام منفصل عن هوية المشغّل ونتيجة فحصه.
- خادم MCP عادي، حتى لو كان مفعّلاً وHealthy ويقدم `run_command`، يجب أن يفشل في اجتياز بوابة `requiresSandbox`.
- فشل التحقق أو انتهاء صلاحية الاعتماد أو تغير البصمة أو غياب Backend يمنع التنفيذ، ولا يؤدي إلى fallback غير معزول.

**اختبارات القبول:** خادم MCP تجريبي يقدم `run_command` دون تسجيله كمشغّل موثوق يجب أن يُرفض؛ خادم موثوق بإعداد صحيح يجتاز الفحص؛ تبديل endpoint أو بصمة الهوية يبطل الثقة؛ Runner غير متاح أو غير متوافق يؤدي إلى منع التنفيذ ورسالة مفهومة.

### A2. نقل ملفات المشروع وخصوصية البيانات — أولوية P0

**المشكلة:** تجهيز snapshot واسع للمشروع مع عدم احترام `request.inputFiles` يوسّع سطح تسريب البيانات. قد تتضمن الملفات المنقولة أسراراً أو إعدادات بناء حساسة، كما أن موافقة المستخدم الحالية قد لا تعرض الملفات والوجهة بوضوح.

**المطلوب:**

- تنفيذ النقل على أساس **ملفّات مصرح بها صراحةً** عبر manifest واضح. لا تنسخ كامل المشروع تلقائياً.
- يجب احترام `request.inputFiles` فعلياً؛ وإذا كان الحقل فارغاً فلا يُفسّر على أنه «كل المشروع».
- كل مسار ملف يجب أن يكون نسبياً إلى Workspace المعتمد. ارفض:
  - absolute paths، و`..`، وNUL bytes، والمسارات الملتبسة بعد normalization.
  - symlinks التي تؤدي خارج جذر المشروع، وhard-link/path tricks غير المسموح بها.
  - ملفات لا يمكن التحقق من ملكيتها أو نوعها أو حجمها.
- إضافة deny rules افتراضية للملفات الحساسة، بما في ذلك على الأقل:
  - `.env*`، `.npmrc`، `.pypirc`، ملفات مفاتيح SSH، ملفات keystore، شهادات ومفاتيح خاصة، ملفات إعدادات السحابة.
  - `.git` metadata إذا لم تكن مطلوبة صراحةً، وملفات بيانات التطبيق الخاصة، ونسخ قواعد البيانات، وملفات secrets المعروفة.
  - `gradle.properties` وأي ملفات إعدادات قد تتضمن credentials؛ لا تُرسل إلا بعد مراجعة محتواها وموافقة استثنائية مخصصة.
- لا تعتمد على deny-list وحدها: استخدم allowlist للملفات المختارة، مع فحص إضافي للأنماط والمحتوى المعروف بأنه سرّي.
- فرض سقوف معلنة وقابلة للتكوين لعدد الملفات، حجم الملف الفردي، والحجم الإجمالي؛ يجب أن تكون الحدود enforced في العميل والخادم.
- إنشاء manifest يتضمن المسار النسبي، الحجم، النوع، hash، وقرار السماح/الرفض لكل ملف. لا يتضمن محتوى الملفات في سجل التدقيق.
- عرض نافذة الموافقة: الكود/الأمر أو hash ومقتطف مناسب، اسم المشغّل والوجهة، الملفات وأحجامها، صلاحية القراءة/الكتابة، سياسة الشبكة، حدود الموارد، وما إذا كانت الملفات ستغادر الجهاز.
- إذا تغير hash لأي ملف أو تغير الأمر أو الوجهة أو سياسة الشبكة بعد الموافقة، تصبح الموافقة غير صالحة ويجب طلب موافقة جديدة.
- الملفات التي لا يسمح بنقلها يجب ألا تنتقل بسبب fallback أو استثناء في snapshot.

**اختبارات القبول:** ملف ضمن allowlist ينتقل؛ ملف خارجها لا ينتقل؛ `.env` و`.npmrc` و`gradle.properties` ومفاتيح SSH والـ keystore لا تنتقل افتراضياً؛ المسارات traversal وsymlink الملتفة تُرفض؛ تجاوز حدود الحجم يُرفض قبل النقل؛ manifest يطابق البايتات الفعلية المرسلة.

### A3. استرجاع مخرجات التنفيذ إلى Workspace

- لا يكتب Runner مباشرةً إلى ملفات Workspace الأصلية.
- تعاد المخرجات إلى منطقة staging/quarantine مؤقتة، مع manifest للملفات الجديدة والمعدلة والمحذوفة وأحجامها وhashes.
- يتحقق التطبيق من المسارات والأنواع والأحجام، ويمنع absolute paths و`..` وsymlinks وأي كتابة خارج جذر المشروع.
- لا تُطبق التغييرات على Workspace إلا بعد تحقق ناجح وموافقة المستخدم عندما تكون العملية مؤثرة أو توسع نطاق التغيير.
- يجب أن يكون تطبيق مجموعة التعديلات ذرياً قدر الإمكان، مع rollback عند الفشل.
- لا يسمح Runner بحذف ملفات المشروع أو استبدال ملفات حساسة أو تغيير ملفات خارج manifest من تلقاء نفسه.

### A4. تقوية حدود الموارد والشبكة — أولوية P1

يجب تعريف Resource Profile لكل فئة مهمة، وفرضه داخل بيئة التنفيذ لا بمجرد إرسال أرقام في الطلب:

- wall-clock timeout.
- memory limit.
- CPU quota أو حد وقت CPU متاح وقابل للقياس.
- عدد العمليات/الخيوط.
- عدد file descriptors.
- حجم الملف الفردي والحجم الإجمالي للكتابة والمساحة المؤقتة.
- إيقاف شجرة العمليات كاملة عند الإلغاء أو timeout.
- منع الشبكة افتراضياً؛ وأي استثناء يحتاج سياسة egress محددة وموافقة واضحة.
- توثيق الحدود التي لا يستطيع Backend فرضها، ومنع وصفها بأنها enforced.

**إصلاح إلزامي:** يجب تمرير `timeoutMs` أو القيمة المعيارية المكافئة من الطلب إلى الخادم إلى العملية الفعلية، وإرجاع سبب الإيقاف الفعلي (`TIMED_OUT`, `CANCELLED`, `RESOURCE_LIMIT`, `EXITED`) لا سبباً تخمينياً من طبقة العميل.

إذا تعذر فرض حد أساسي مطلوب على Backend معيّن، يجب أن يرفض ذلك الـ Backend نوع المهمة غير المتوافق، لا أن ينفذها بتخفيف صامت.

### A5. دورة حياة التشغيل وIdempotency — أولوية P1

- عرّف State Machine صريحة، على الأقل: `CREATED → APPROVED/QUEUED → RUNNING → SUCCEEDED | FAILED | CANCELLED | TIMED_OUT`.
- بدء التشغيل عملية واحدة فقط لكل `runId`. تكرار جمع Flow أو إعادة فتح شاشة أو إعادة بث الأحداث لا يعيد التنفيذ.
- يجب فصل `startRun()` عن `observeEvents()`؛ جمع الأحداث البارد لا يطلق أمراً تنفيذياً.
- لا تُسجل الحالة `RUNNING` إلا بعد تأكيد بدء العملية من Backend.
- طلب الإلغاء idempotent ويُنهي process tree، ويعيد حالة نهائية واحدة.
- يجب التعامل مع فقد الاتصال واستعادة الحالة دون إعادة تشغيل الأمر تلقائياً.

### A6. إصلاح ربط الموافقة البشرية — أولوية P0/P1

**المشكلة:** تسليح إعادة المحاولة في Coroutine منفصلة عن إطلاق retry قد يسبب race؛ كما أن تخزين الموافقات بحسب `toolName` وحده لا يضمن ارتباطها بالتنفيذ الصحيح.

**المطلوب:**

- ربط الموافقة بـ `approvalId + executionId + toolCallId + runId`، وبـ hash للكود/الأمر وmanifest الملفات والوجهة والسياسة والـ Resource Profile.
- اجعل انتقال حالة الموافقة إلى Approved وإتاحتها لإعادة المحاولة عملية ذرية ومتسلسلة؛ لا تعتمد على سباق Coroutineين.
- الموافقة One-shot، ولا يعاد استخدامها لتشغيل آخر أو محتوى متغير.
- أي تغيير في الكود أو الملفات أو المشغّل أو صلاحيات الكتابة/الشبكة يبطل الموافقة.
- معالجة انتهاء الصلاحية، الرفض، الإلغاء، retry failure، وتكرار callback بصورة صريحة.
- يجب ألا تنفذ إعادة المحاولة قبل أن تصبح موافقة التنفيذ المحددة قابلة للاستهلاك فعلياً.

### A7. سجلات التدقيق وحماية الأسرار — أولوية P0

- يمنع تسجيل الأمر الكامل أو الكود أو محتوى الملفات أو environment variables أو bearer tokens أو headers الحساسة في `runner-audit.jsonl` أو Android logs.
- استبدل ذلك بسجل منظم يتضمن: `runId`, `executionId`, هوية Runner، حالة القرار، اسم الأداة، hashes، قائمة الملفات المسموح بها، أوقات البداية والنهاية، exit code، وأسباب المنع بعد redaction.
- لا تسجل أسماء ملفات حساسة إن كان الاسم نفسه كاشفاً لسر؛ استخدم تصنيفاً أو hash عند الحاجة.
- أضف اختبارات تسرب تتحقق من غياب عينات canary secrets من كل السجلات والمخرجات والتقارير.
- يجب أن تكون سجلات التدقيق غير قابلة لتغيير محتواها بواسطة الأمر الجاري تنفيذه، مع حدود حجم وrotation واحتفاظ معقول.

### A8. صحة بروتوكول MCP

- حافظ على الفصل بين MCP notifications وrequests. لا تُصنف `notifications/initialized` أو أي notification على أنها `tools/list` أو استدعاء أداة.
- اختبارات protocol تغطي `initialize`, notifications، `tools/list`, `tools/call`, الأخطاء، رفض egress، وقطع الاتصال.
- لا تُسجل bearer tokens أو رؤوس المصادقة.
- لا يعتبر نجاح MCP handshake دليلاً على Sandbox كما ورد في A1.

### A9. وضوح دعم أدوات البرمجة

- يعلن Runner عن أنواع المهام واللغات وأدوات البناء التي يدعمها فعلياً، مع إصداراتها.
- لا يُعرض `run_tests` على أنه يدعم Gradle أو Android build إذا كان منفذه لا يدعم ذلك.
- إذا كان التنفيذ الحالي يدعم Python `unittest` فقط، فيجب أن تعكس الواجهة والـ capability metadata ذلك صراحةً.
- إضافة دعم Gradle/Android داخل Runner ليست شرطاً للادعاء بالإنجاز؛ لكنها لا تُعلن مدعومة قبل إثباتها باختبارات تكامل حقيقية.

## 5. نطاق العمل — المسار B: Android Local Sandbox Research & PoC

### B1. الهدف وحدود PoC

إنشاء إثبات جدوى داخل التطبيق يختبر تشغيل عملية محلية منخفضة الصلاحيات، مستقلة عن UID التطبيق الرئيسي، واستقبال ملفات محددة وإرجاع نتائجها عبر IPC. الهدف ليس بناء توزيعة Linux كاملة أو بديل Termux خلال هذه المهمة.

الطبقة الأساسية المقترحة هي Android Service مع `android:isolatedProcess="true"`، وتبقى واجهة التطبيق الرئيسية وسيطاً موثوقاً (`Sandbox Broker`). لا يكفي `android:process=":sandbox"` لأنه لا يثبت UID أمني منفصل.

### B2. المشاريع المطلوب فحصها

يجب إعداد جدول دمج فعلي لكل مشروع: آخر commit/release تم فحصه، الترخيص الفعلي لكل جزء منسوخ، الاعتماديات، ABI، minSdk، طريقة البناء، حجم الناتج، الثغرات المعروفة، الاختبارات، وإمكانية التشغيل داخل isolated process.

| المشروع | الاستخدام المسموح في هذه المهمة | الحد الأمني/الترخيصي |
|---|---|---|
| [Termux](https://github.com/termux/termux-app) ومكتبتا [`terminal-view`](https://github.com/termux/termux-app/tree/master/terminal-view) و[`terminal-emulator`](https://github.com/termux/termux-app/tree/master/terminal-emulator) | دراسة/استخدام محاكي الطرفية وعرضها. المكتبتان Apache 2.0 بحسب توضيح المشروع. ابدأ بفحص release ثابت مثل `0.118.0` بدلاً من `master-SNAPSHOT`، وتحقق من `minSdk` والاعتماديات في النسخة المختارة. | لا تنسخ تطبيق Termux كاملاً أو `termux-shared` قبل مراجعة ترخيص كل مكون. تطبيق Termux نفسه GPLv3-only مع استثناءات محددة لمكتبات الطرفية. الطرفية ليست Sandbox. |
| [PRoot](https://github.com/termux/proot) | تجربة Linux userspace/rootfs وتوافق الأدوات. | PRoot يعتمد ptrace ومحاكاة user-space؛ لا يعد حد أمان مستقلاً ولا بديلاً عن Android UID/SELinux. راجع GPL والتبعيات قبل النسخ أو الربط. |
| [abwrap-android](https://github.com/dukmu/abwrap-android) | فحص وبناء تجربة اختيارية لتقييد نظام الملفات فوق Android process isolation. | ترخيص MIT بحسب المستودع وقت الفحص. لا يوفر PID/IPC/Network namespaces أو UID remapping أو cgroups. لا يُعتمد كحد أمني وحيد. افحص صلاحيات seccomp/ptrace والتوافق مع OEM. |
| [WAMR](https://github.com/wasm-micro-runtime/wasm-micro-runtime) | PoC لتشغيل WASM بواجهات Host API محدودة، كمسار تنفيذ ضيق الصلاحيات. | Apache 2.0. ليس بديلاً عن Bash أو Linux shell أو Gradle. يجب تعطيل/عدم تصدير قدرات WASI والشبكة والملفات غير المصرح بها. |
| [UserLAnd](https://github.com/CypherpunkArmory/UserLAnd) | مرجع معماري لإدارة rootfs والجلسات فقط. | لا يُدمج التطبيق كاملاً قبل فحص بنية المشروع والرخص والتبعيات. PRoot لا يثبت العزل الأمني المطلوب. |
| Andronix | مرجع لسلوك تثبيت وتشغيل بيئات Linux عند الحاجة. | التطبيق الرئيسي مغلق المصدر؛ لا تنسخ أو تستخرج شيفرته. يسمح فقط باستخدام أجزاء مفتوحة المصدر ذات ترخيص واضح وبعد مراجعة منفصلة. |

**قاعدة الترخيص:** لا يُنسخ كود من مشروع قبل تحديد الملف وإصدار المصدر ورخصته وإضافة الإشعارات المطلوبة إلى `THIRD_PARTY_NOTICES` أو نظام التراخيص المعتمد في المستودع. لا يُفترض أن ترخيص المستودع ينطبق على كل dependency أو submodule.

### B3. تصميم Android Local Sandbox المطلوب إثباته

التقسيم المقترح:

1. **Main App / Sandbox Broker:** يملك الموافقات والسياسات وWorkspace وRoom وKeystore وسجلات التدقيق.
2. **Android Isolated Service:** خدمة معلنة بـ `android:isolatedProcess="true"`، لا تحصل على صلاحيات التطبيق الرئيسية ولا تفتح بياناته الخاصة بالمسار.
3. **IPC File Broker:** يمرر الملفات المحددة فقط عبر Binder و`ParcelFileDescriptor` أو واجهة نقل مكافئة محدودة. لا يُمرر مسار مجلد المشروع كاملاً ولا يمنح service وصولاً عاماً إلى ContentResolver أو قواعد البيانات.
4. **Local Runtime Adapter:** Adapter يطبق `IsolatedExecutionRunnerPort` الموجود إن كان ذلك ممكناً دون كسر العقد الحالي. لا تنشئ Runtime API موازية قبل إثبات الحاجة.
5. **Result Staging/Validator:** يستقبل نواتج محدودة ويتحقق منها قبل إعادتها إلى Workspace.

### B4. قيود Android التي يجب اختبارها لا افتراضها

- يجب إثبات اختلاف UID للعملية المعزولة عن UID التطبيق الرئيسي على الجهاز المستهدف.
- يجب اختبار أن الخدمة لا تستطيع فتح Room/Keystore وملفات التطبيق الخاصة عبر المسار، وأنها لا ترى إلا file descriptors الممررة لها.
- اختبار network denial فعلياً (DNS وTCP وUDP) على نسخ Android/OEM المختبرة؛ لا تعتمد على افتراض أن كل جهاز يتصرف بالتطابق نفسه.
- Android 10+ مع targetSdk 29+ يفرض قيود W^X على تنفيذ ملفات ELF من مجلدات التطبيق القابلة للكتابة. لا تبنِ الخطة على كتابة binary في data directory ثم `execve` مباشرةً.
- أي أدوات تنفيذ أصلية يجب أن تكون ABI متوافقة ومعبأة بطريقة Android مسموح بها. لا تستخدم LD_PRELOAD أو linker workaround إلا بعد مراجعة أمنية واختبار توافق منفصل، ولا تجعل ذلك يتجاوز process isolation.
- `bindIsolatedService` متاح من API 29 لتعدد مثيلات الخدمة؛ على API 24–28 يجب توفير مسار خدمة معزولة واحدة متسلسلة أو إظهار عدم دعم التوازي. لا تسقط minSdk 24 بلا مبرر.
- لا تفترض أن PRoot أو abwrap سيعملان داخل isolated process لمجرد عملهما في Termux. اختبر ptrace وseccomp وchild process behavior مباشرةً.

### B5. PoC إلزامي واختبارات القبول

يجب أن يثبت PoC، على الأقل:

1. عملية الخدمة تعمل تحت UID مختلف عن التطبيق الرئيسي.
2. فشل فتح ملفات Room وKeystore وملفات التطبيق الخاصة عبر المسار.
3. نجاح تمرير ملف واحد أو مجموعة ملفات مصرح بها فقط عبر FD broker.
4. رفض فتح ملف غير ممرر حتى لو عرف العامل مساره في التطبيق الرئيسي.
5. رفض path traversal والروابط الرمزية والمخرجات خارج مساحة staging.
6. تشغيل `/system/bin/sh` أو بديل shell/Interpreter محدود، ثم تشغيل child process، إذا كان ذلك مدعوماً من صورة Android المختبرة.
7. اختبار إلغاء العملية وإنهاء descendants وعدم استمرارها بعد إغلاق التشغيل.
8. اختبار timeout حقيقي وقياس أنه يوقف التنفيذ ضمن حد موثق.
9. اختبار memory/process/file-size/storage ceilings؛ الحدود التي لا يمكن فرضها يجب تسجيلها كفجوة لا كنجاح.
10. اختبار DNS/TCP/UDP؛ الافتراضي يجب أن يكون الرفض، وأي اختلاف OEM يجب أن يؤدي إلى عدم إعلان profile بأنه network-isolated.
11. إعادة ملف نتيجة من الخدمة عبر broker، والتحقق من hash والمسار، دون منح الخدمة كتابة مباشرة إلى Workspace.
12. اختبار على API 24–28 (خدمة واحدة) وAPI 29+، مع جهاز ARM64 فعلي واحد على الأقل للـ PoC النهائي.

يمكن تجربة تركيبات منفصلة: isolated service وحدها، isolated service + abwrap، isolated service + PRoot، وWAMR داخل isolated service. لا تجمع كل الطبقات في أول تجربة؛ يجب معرفة أي مكوّن يضيف العزل وأيها يضيف التوافق.

**شرط توقف:** إذا لم يستطع الـ PoC إثبات UID المنفصل، أو أمكن فتح بيانات التطبيق غير الممررة، أو فشل إيقاف العمليات والموارد على نحو موثوق، لا يتم التحايل على القيود. يصنف المسار المحلي `NOT READY`، وتظل المهام الحساسة على External Runner موثوق أو تُعطّل.

## 6. التكامل مع بنية AI‑V0 الحالية

- افحص `IsolatedExecutionRunnerPort` و`CodingToolchainService` و`AdmissionControlService` و`SandboxLifecycleService` ومسارات MCP قبل أي تعديل.
- يُفضل إضافة `AndroidIsolatedProcessRunnerAdapter` كتنفيذ جديد للمنفذ القائم، إذا أثبت PoC أن ذلك يتوافق مع العقد. لا تكسر adapters أو contracts الحالية دون سبب موثق واختبارات regression.
- يبقى `McpSandboxRunnerAdapter` مساراً خارجياً مستقلاً. لا تخلط اكتشاف خدمات MCP العامة باكتشاف المشغل المحلي.
- يختار Admission Control المشغل بناءً على متطلبات المهمة، الثقة، القدرات والموارد. لا يختار المشغل لمجرد توفره.
- يجب أن تكون سياسة الاختيار صريحة: Local Isolated Process للمهام الصغيرة التي اجتازت حدود PoC؛ External Trusted Runner للمهام الثقيلة أو غير المدعومة محلياً؛ Reject عندما لا يتوفر مسار آمن.
- لا يوجد مسار ثالث ينفذ الأمر مباشرةً في Main App process.

## 7. تجربة المستخدم والواجهة

النطاق هنا هو وظائف لازمة للتحكم الآمن، لا إعادة تصميم Studio أو بقية الواجهات:

- عرض نوع المشغّل ومكان التنفيذ بوضوح: `Local Android Isolated`, أو `Trusted External Runner`, أو `Unavailable`.
- إظهار حالة التحقق من العزل؛ لا تستخدم كلمة «معزول» إذا كان المتاح مجرد PRoot أو MCP عادي.
- عند الموافقة، اعرض الكود/الأمر، الوجهة، الملفات، أذونات القراءة والكتابة، الشبكة، وحدود الموارد.
- عرض stdout وstderr وexit code وحالة التشغيل والمدة، مع إخفاء الأسرار.
- توفير Cancel فعلي ينهي process tree.
- إذا لم يتوفر Runner آمن، تعطّل الأداة مع سبب محدد بدلاً من السماح بتنفيذ أقل حماية.
- الحفاظ على إصلاح keyboard overlap في ChatComposer والطرفية؛ يجب اختبار keyboard resize/insets على أحجام شاشة مختلفة وRTL.
- تبقى صلاحية Terminal من Studio خاضعة لنفس Admission/Approval/Runner policies المستخدمة من الوكيل. لا تنشئ مساراً أقل حوكمة للأوامر المكتوبة يدوياً.

## 8. القرارات العشرة المعتمدة لهذه المهمة

هذه القرارات محسومة ضمن نطاق العقد ولا تترك للوكيل ليختار عكسها دون طلب تغيير رسمي:

1. **Android `isolatedProcess` هو الحد الأمني الأساسي للتنفيذ المحلي**؛ `android:process` وحده غير مقبول كبديل.
2. **نقل الملفات عبر FD broker وبقائمة سماح صريحة**؛ لا تمرير مجلد Workspace أو مساره كاملاً إلى العامل المعزول.
3. **تُقتبس مكتبات Termux الطرفية المحددة فقط عند الحاجة**؛ لا يُدمج تطبيق Termux كاملاً ولا يُفترض أن GPL أو استثناءات المكتبات متطابقة.
4. **PRoot طبقة Linux userspace/توافق وليست Security Boundary**؛ لا يسمح له وحده بتجاوز `requiresSandbox`.
5. **abwrap طبقة تجريبية اختيارية لتقييد الملفات فقط**؛ ليس بديلاً عن Android UID/SELinux ولا عن العزل الشبكي أو PID/IPC.
6. **WAMR مسار اختياري لتشغيل WASM بقدرات Host API محدودة**؛ لا يُعامل كطرفية Linux عامة.
7. **لا تنفيذ محلي fallback داخل Main App process مطلقاً** عند تعذر العزل أو فشل التحقق.
8. **الشبكة Deny-by-default** في كل من Local وExternal Runner، وأي سماح استثنائي محدد وموافق عليه لكل تشغيل.
9. **الموافقة البشرية one-shot ومربوطة بالتنفيذ والكود والملفات والوجهة والسياسة والموارد**؛ تغيير أي منها يبطلها.
10. **External MCP Runner وAndroid Local Runner مساران منفصلان** تحت `IsolatedExecutionRunnerPort`؛ لا يكتسب أي MCP server عام صفة Sandbox تلقائياً، ويظل المشغّل الخارجي للأعمال الثقيلة.

## 9. ما هو خارج النطاق

لا تشمل هذه المهمة:

- بناء توزيعة Ubuntu/Debian/Arch كاملة أو منافسة Termux في إدارة الحزم.
- دعم كل لغات البرمجة أو ضمان بناء Android/Gradle داخل Local Sandbox.
- توفير Desktop/Wayland/VNC أو بيئة رسومية Linux.
- منح Root أو Shizuku أو صلاحيات نظام خاصة.
- تعطيل سياسات Android أو استخدام ثغرات OEM لتوسيع الصلاحيات.
- دمج شيفرة Andronix المغلقة أو نسخ تطبيق UserLAnd كاملاً دون مراجعة ترخيصية.
- تفعيل الشبكة تلقائياً لتنزيل dependencies.
- إعادة تصميم عامة لـ Studio أو Chat أو Budget أو باقي المرحلة السادسة.
- إصلاح ديون تقنية غير مرتبطة مباشرةً بمسار التنفيذ الآمن؛ توثق كديون منفصلة مع أثرها.

## 10. خطة التنفيذ وبوابات الخروج

### Gate 0 — Baseline & Threat Model

- إعادة التحقق من الفرع وHEAD وPR وقاعدة `main`.
- جرد مسارات التنفيذ الفعلية من الوكيل والطرفية حتى Backend، وتحديد مواضع admission/approval/audit/file transfer.
- كتابة threat model يحدد الأصول، مصادر التهديد، حدود الثقة، وأثر كل مسار.
- لا يبدأ تعديل أمني واسع قبل إرفاق هذا الجرد.

**شرط الخروج:** baseline متطابق أو محدث وموثق؛ كل مسار تنفيذ معروف؛ مخاطر P0/P1 مربوطة بملفات ودوال واختبارات.

### Gate 1 — External Runner Security Closure

- إغلاق A1 وA2 وA3 وA6 وA7 وA8 أولاً.
- بعدها A4 وA5 وA9.
- إضافة regression tests لكل خلل مكتشف.

**شرط الخروج:** لا يوجد MCP server عادي يتجاوز sandbox؛ لا نقل ملفات خارج manifest؛ لا تسرب أسرار؛ الموافقات لا تعاد استخدامها؛ تشغيل واحد لكل runId؛ الحدود الفعلية موثقة.

### Gate 2 — Android Local Sandbox Feasibility

- تنفيذ مقارنة دمج موثقة للمشاريع في B2.
- بناء isolated service minimal prototype وFD broker.
- اختبار shell/child process والملفات والشبكة والموارد على Android فعلي.
- اختبار مكونات Termux/PRoot/abwrap/WAMR بشكل منفصل وإضافة ما يثبت فقط.

**شرط الخروج:** تقرير PoC بنتائج PASS/FAIL/NOT VERIFIED لكل اختبار في B5، وقرار `READY FOR LIMITED INTEGRATION` أو `NOT READY` مع الأدلة.

### Gate 3 — Minimal Integration & UX

- إضافة Adapter محلي فقط إذا اجتاز Gate 2.
- توصيله بالـ Admission Control وApproval Gate القائمين.
- إضافة capability/status UX الضروري.
- إبقاء Local Sandbox غير متاح للمهام غير المدعومة.

**شرط الخروج:** لا توجد مسارات تنفيذ موازية أو fallback غير معزول؛ جميع حالات runner ظاهرة ومختبرة.

### Gate 4 — Regression, CI, Device Validation & Delivery

- تنفيذ الاختبارات الموضحة في القسم 11.
- تشغيل محاكاة محلية للـ runner والـ MCP server قبل التسليم.
- اختبار على Android Emulator، وجهاز Android فعلي ARM64 للـ Local PoC.
- إنتاج تقرير نتائج نهائي وملف Patch واحد قابل للتطبيق على `main` الحالي.

**شرط الخروج:** كل معايير القبول في القسم 12 PASS أو توجد استثناءات موثقة لا تمس P0؛ لا يتم إعلان اكتمال أمني مع أي P0 مفتوح.

## 11. الاختبارات والتحقق الإلزامي

### 11.1 Android/Kotlin

- Kotlin compile لكل الوحدات المتأثرة.
- Unit tests وinstrumentation tests ذات الصلة.
- Regression tests لـ Admission Control وApproval Gate وRunner selection وtool loop.
- Debug APK وRelease AAB.
- lint/static checks المستخدمة في CI.
- اختبارات حالات فشل Binder/runner disconnect/timeout/cancellation.

### 11.2 MCP & External Runner

- اختبار جميع MCP protocol messages، مع notifications منفصلة عن requests.
- اختبار auth failure وtoken rotation وعدم ظهور token في logs.
- اختبار untrusted MCP server يقدم `run_command`.
- اختبار runner trust pin mismatch وbackend unavailable.
- تشغيل `tools/sandbox-runner/test_server.py` أو suite المحدثة على CI، لا الاكتفاء باختبارات Kotlin.
- اختبار Bubblewrap/backend على بيئة CI تدعم متطلباته؛ إذا لم تستطع بيئة CI تشغيله، يجب أن يظهر الاختبار `SKIPPED/UNVERIFIED` لا `PASS`.
- اختبار filesystem traversal/symlink/secret exclusion/output staging.
- اختبار الموارد والشبكة والإلغاء وexactly-once run.

### 11.3 Android Local PoC

تطبيق مصفوفة B5 وتسجيل إصدار Android وAPI level وOEM وABI ونوع الجهاز لكل تجربة. النتائج لا تعمم خارج الأجهزة المختبرة.

### 11.4 المحاكاة المحلية قبل التسليم

يجب تشغيل Local Simulation حقيقية تشمل:

1. MCP server وهمياً غير موثوق يعرض `run_command`.
2. Trusted runner مع config صحيح وآخر ببصمة غير صحيحة.
3. مشروع اختبار يحتوي ملفات عادية وأسراراً وهمية ومسارات traversal وsymlink.
4. أوامر ناجحة وفاشلة وtimeout وcancel وresource exhaustion.
5. الموافقة والرفض والتكرار وتغيير الكود/manifest بعد الموافقة.
6. جمع event stream أكثر من مرة للتأكد من عدم إعادة التشغيل.
7. استرجاع ملف ناتج والتحقق من أنه لا يكتب خارج staging.

تُرفق أوامر التشغيل والنتائج الخام المختصرة وسجلات الاختبار المنقحة. لا تُرفق أسرار أو محتويات ملفات حساسة.

## 12. معايير القبول النهائية

لا تعتبر المرحلة مكتملة ولا يصبح PR جاهزاً للدمج إلا عند تحقق جميع البنود التالية:

- [ ] لا يمكن لخادم MCP عادي أن يتجاوز `requiresSandbox` عبر اسم أداة أو handshake.
- [ ] اختيار المشغّل قائم على اعتماد موثوق وفحص صلاحياته وقدراته، لا Boolean عام.
- [ ] كل ملف يخرج من Workspace موجود في manifest معتمد؛ الملفات الحساسة ممنوعة افتراضياً.
- [ ] موافقة المستخدم تعرض الوجهة والملفات والـ hashes/النطاق والصلاحيات والشبكة والموارد.
- [ ] أي تعديل بعد الموافقة يبطل الموافقة ويطلب واحدة جديدة.
- [ ] لا يكتب Runner مباشرةً إلى Workspace؛ كل المخرجات تمر عبر staging/validation.
- [ ] توجد حدود موارد وشبكة enforced أو يمنع تنفيذ المهمة عند غيابها.
- [ ] timeout/cancel ينهيان process tree ويعكسان السبب الفعلي.
- [ ] event observation لا يكرر التنفيذ، ولكل runId تنفيذ واحد.
- [ ] لا توجد أسرار أو أوامر كاملة في سجلات التدقيق أو Android logs.
- [ ] MCP notifications لا تُعامل كطلبات أو أدوات.
- [ ] دعم اللغات وأدوات البناء المعلن يطابق الواقع والاختبارات.
- [ ] Android Local PoC يثبت UID separation وFD allowlisting واختبارات الملفات والعمليات والشبكة والموارد على الأجهزة المحددة.
- [ ] إذا فشل Local PoC، يكون Local Sandbox غير متاح بوضوح، دون fallback غير معزول.
- [ ] جميع اختبارات Kotlin/Android وRunner وCI المطلوبة أعلاه منفذة ونتائجها مرفقة.
- [ ] لا يوجد P0 مفتوح، ولا P1 أمني مخفي أو مؤجل بصياغة توحي بأنه محلول.
- [ ] توثيق الترخيص لكل مكوّن مقتبس مكتمل.
- [ ] ملف Patch واحد قابل للتطبيق على أحدث `main`، مع SHA الأساس وأوامر `git apply`/`git am` ونتيجة تحقق نظافة التطبيق.

## 13. التسليمات المطلوبة

يجب أن يتضمن التسليم النهائي:

1. **Patch واحد:** `ai-v0-fix-agent-sandbox-completion.patch` أو اسم مكافئ، مبني على أحدث `main` موثق، لا سلسلة تعليمات يدوية لتعديل الملفات.
2. **تقرير مراجعة:** ما أُصلح، وما لم يُصلح، مع ربط كل بند بملفات ودوال واختبارات.
3. **Threat Model / Security Notes:** حدود الثقة ومخاطر كل Backend وسياسة fallback.
4. **Android Local Sandbox PoC Report:** مصفوفة PASS/FAIL/NOT VERIFIED، ونتائج الأجهزة وقرار الجاهزية.
5. **Third-party Notices:** أسماء المشاريع والنسخ والتراخيص والملفات المقتبسة والتعديلات.
6. **Test Evidence:** أوامر build/test/e2e ونتائجها وروابط CI وآثار الفشل إن وجدت.
7. **Technical Debt Register:** كل ما خرج عن النطاق، مع P-level والأثر الأمني وسبب التأجيل؛ لا تستخدم TODO أو Placeholder لإخفاء عمل ناقص.
8. **State Update:** تحديث ملفات الحالة المعتمدة في المشروع، بما فيها `.project/state.md` و`.project/state.json` إن كانت موجودة ومعتمدة في الفرع، دون اختلاق حالة نجاح.

يجب ألا يحتوي التسليم على مفاتيح أو tokens أو ملفات rootfs ضخمة أو أدوات تنفيذ غير مرخصة. ملفات الثنائيات المولدة لا تدخل المستودع إلا إذا كانت سياسة المشروع تسمح بذلك وتم توثيق مصدرها ورخصتها وABI وحجمها.

## 14. قواعد التنفيذ والتواصل

- اتبع التسلسل: **Observe → Diagnose → Design → Implement → Verify → Deliver**.
- لا تبدأ بتغيير واجهة أو دمج dependencies قبل فحص البنية الحالية وكتابة threat model.
- لا تحذف اختبارات فاشلة أو تخفّض assertion أو تغيّر baseline لتصبح النتائج خضراء.
- لا تستخدم أسماء عامة مثل `isSandboxed=true` إذا كانت القيمة لا تعكس تحققاً حقيقياً.
- لا تُخفِ فشل أداة أو Backend خلف رسالة نجاح جزئية.
- عند وجود قيد Android/OEM، وثّقه بنتيجة اختبار، ولا تتجاوزه بزيادة صلاحيات التطبيق.
- إذا كان جزء غير قابل للتحقق في البيئة المتاحة، سجله `UNVERIFIED` مع سبب محدد، ولا تضعه في خانة PASS.
- لا تدمج PR #16 إلى `main` ولا تغلقه قبل تسليم الأدلة وموافقة مالك المشروع.

## 15. المراجع الأولية

المراجع التالية نقطة بداية للفحص، ويجب تثبيت commit/tag المستخدم في تقرير التنفيذ:

- Android Service manifest — `android:isolatedProcess`: https://developer.android.com/guide/topics/manifest/service-element
- Android `Context.bindIsolatedService`: https://developer.android.com/reference/android/content/Context#bindIsolatedService(android.content.Intent,android.content.Context.BindServiceFlags,java.lang.String,java.util.concurrent.Executor,android.content.ServiceConnection)
- Android `ParcelFileDescriptor`: https://developer.android.com/reference/android/os/ParcelFileDescriptor
- Termux app and license: https://github.com/termux/termux-app
- Termux license exceptions for terminal libraries: https://github.com/termux/termux-app/blob/master/LICENSE.md
- Termux library integration and published versions: https://github.com/termux/termux-app/wiki/Termux-Libraries
- Termux PRoot fork: https://github.com/termux/proot
- abwrap Android: https://github.com/dukmu/abwrap-android
- WAMR: https://github.com/wasm-micro-runtime/wasm-micro-runtime
- UserLAnd: https://github.com/CypherpunkArmory/UserLAnd
- AI‑V0 PR #16: https://github.com/mualmahdy/ai-v0/pull/16

**ملاحظة توثيقية:** أعداد النجوم والشعبية ليست معيار قبول. معيار القبول هو توافق الكود الحالي، الترخيص، الأمن، Android API/ABI، ونتيجة PoC قابلة لإعادة الإنتاج.

---

**نهاية العقد — أي تغيير في القرارات العشرة أو تخفيف لشرط أمني P0 يتطلب طلب تغيير موثقاً وموافقة مالك المشروع قبل التنفيذ.**
