# فهرس وثائق AI-V0

ابدأ من هنا. آخر مطابقة: **2026-12-30** على `main@0e4c3e1`.

| أريد أن أعرف… | الملف |
|---|---|
| حالة كل مرحلة ودليلها | [STATUS.md](STATUS.md) |
| ما المفتوح الآن (ديون وقرارات) | [OPEN-ITEMS.md](OPEN-ITEMS.md) |
| لماذا اتُّخذ قرار ما (D-1 … D-16) | [PRODUCT-DECISIONS.md](PRODUCT-DECISIONS.md) |
| النص الكامل للديون | [السجل المركزي](TECH-DEBT-REGISTER.md) · [ملحق 5](TECH-DEBT-REGISTER-PHASE5-ADDENDUM-2026-12-29.md) · [ملحق 6](TECH-DEBT-REGISTER-PHASE6-ADDENDUM.md) |
| ثوابت المحادثة التي لا تُكسر | [CHAT-FINAL-CLOSURE.md](CHAT-FINAL-CLOSURE.md) |
| توقيع الإصدار | [RELEASE-SIGNING.md](RELEASE-SIGNING.md) |
| العمل الجاري | [active/](active/README.md) |

## الأرشيف (`completed/`)

| المجلد | المحتوى |
|---|---|
| [2026-09-backend-hardening](completed/2026-09-backend-hardening/) | التدقيق، الحوكمة، التنفيذ المحكوم، إغلاق الفجوات |
| [2026-09-ui-and-product-closure](completed/2026-09-ui-and-product-closure/) | شرائح إعادة التصميم، إغلاق المنتج، تسليم الإسعاف |
| [2026-11-integration-economics-rctevd](completed/2026-11-integration-economics-rctevd/) | التكامل الوظيفي، الحوكمة الاقتصادية، RCTEVD |
| [phase-0-navigation](completed/phase-0-navigation/) | المرحلة 0 والخطوات 1–3 (التنقل وبنية المعلومات) |
| [phase-3](completed/phase-3/) | أساسيات التصميم واللغة |
| [phase-4](completed/phase-4/) | هندسة مساحة العمل |
| [phase-5](completed/phase-5/) | تجربة مساحة العمل الأساسية |
| [phase-6](completed/phase-6/) | المراكز الخمسة، الاستوديو، مركز الميزانية |

> **انتبه:** أرقام المراحل تكررت. `Phase 1` في سبتمبر، و`Phase 5–13` داخل `UI-REDESIGN-TRACK`، **ليست** مراحل ديسمبر التي تحمل الأرقام نفسها. مجلدات `phase-3…6` تخص ديسمبر فقط.

## البحث

يعمل على Windows وTermux من جذر المستودع:

```bash
git grep -n "TD-P4-01" -- docs              # بمعرّف
git grep -in "keyboard" -- docs             # بكلمة
git grep -n "TD-" -- docs/OPEN-ITEMS.md     # ديون TD المفتوحة
git ls-files "docs/completed/phase-5"       # ملفات مرحلة
```

| بادئة المعرّف | أين تعريفه |
|---|---|
| `TD-P4-*` · `D-FIW-*` · `D-RCTE-*` | TECH-DEBT-REGISTER.md |
| `TD-P5-*` · `TD-P6-*` | ملحقا السجل |
| `P3-D*` | completed/phase-3 |
| `P6-R*` · `P6-D*` | completed/phase-6/PHASE-6-DEFECT-REGISTER.md |
| `OD-P5-*` | completed/phase-5 (العقد) |
| `OD-01…08` | completed/phase-0-navigation |
| `DEBT-*` · `2B-*` | ECONOMIC-GOVERNANCE-ROADMAP.md |
| `D-1…D-16` | PRODUCT-DECISIONS.md |
