/* AI-V0 Phase 0 mockups — vanilla interactivity for the THREE approved
   navigation modes (decision freeze 2026-12-07, record D-14):
     Mode 1 Bottom Navigation  — Lock Taskbar setting + collapse/hide/recall
     Mode 2 Side Navigation    — primary sidebar + optional secondary sidebar
                                 (independent state, no destination change)
     Mode 3 Adaptive Navigation — default recommended.
   Language toggle (AR/EN + dir), screen tabs, per-frame toggles.
   These are standalone comparison models — no app code. */
(function () {
  "use strict";

  function applyLang(lang) {
    var rtl = lang === "ar";
    document.documentElement.lang = lang;
    document.documentElement.dir = rtl ? "rtl" : "ltr";
    document.querySelectorAll("[data-ar]").forEach(function (el) {
      var v = rtl ? el.getAttribute("data-ar") : el.getAttribute("data-en");
      if (v !== null) el.textContent = v;
    });
    document.querySelectorAll(".lang-btn").forEach(function (b) {
      b.classList.toggle("on", b.getAttribute("data-lang") === lang);
    });
    try { localStorage.setItem("p0lang", lang); } catch (e) {}
  }

  function switchScreen(name) {
    document.querySelectorAll(".screen").forEach(function (s) {
      s.classList.toggle("on", s.getAttribute("data-screen") === name);
    });
    document.querySelectorAll(".navitem, .rl, .dr-item").forEach(function (n) {
      n.classList.toggle("on", n.getAttribute("data-nav") === name);
    });
    document.querySelectorAll(".screen-btn").forEach(function (b) {
      b.classList.toggle("on", b.getAttribute("data-screen-btn") === name);
    });
    try { localStorage.setItem("p0screen", name); } catch (e) {}
  }

  function setMode(k) {
    document.body.className = "mode-" + k;
    document.querySelectorAll(".mode-btn").forEach(function (b) {
      b.classList.toggle("on", b.getAttribute("data-mode") === k);
    });
    try { localStorage.setItem("p0mode", k); } catch (e) {}
  }

  function resetBottomBar(frame) {
    var nb = frame.querySelector(".navbar");
    var app = frame.querySelector(".app");
    if (nb) nb.classList.remove("b-collapse", "b-hidden");
    if (app) app.classList.remove("bar-hidden");
    var cb = frame.querySelector('[data-toggle="collapse"]');
    if (cb) cb.classList.remove("on");
  }

  document.addEventListener("DOMContentLoaded", function () {
    // clone the shared app + screens templates into every frame
    var appTpl = document.getElementById("app-tpl");
    var scrTpl = document.getElementById("screens-tpl");
    if (appTpl && scrTpl) {
      document.querySelectorAll(".frame").forEach(function (f) {
        var app = appTpl.content.firstElementChild.cloneNode(true);
        f.appendChild(app);
        var content = app.querySelector("[data-screens]");
        if (content) content.appendChild(scrTpl.content.cloneNode(true));
      });
    }

    // mode switching — the three APPROVED modes only (decision freeze 2026-12-07)
    document.querySelectorAll(".mode-btn").forEach(function (b) {
      b.addEventListener("click", function () { setMode(b.getAttribute("data-mode")); });
    });
    var mode = "adaptive"; // the default recommended choice
    try {
      localStorage.removeItem("p0alt"); // legacy five-alternative key (superseded)
      var saved = localStorage.getItem("p0mode");
      if (saved === "bottom" || saved === "side" || saved === "adaptive") mode = saved;
    } catch (e) {}
    setMode(mode);

    // language
    var lang = "ar";
    try { lang = localStorage.getItem("p0lang") || "ar"; } catch (e) {}
    applyLang(lang);
    document.querySelectorAll(".lang-btn").forEach(function (b) {
      b.addEventListener("click", function () { applyLang(b.getAttribute("data-lang")); });
    });

    // screen tabs
    document.querySelectorAll(".screen-btn").forEach(function (b) {
      b.addEventListener("click", function () { switchScreen(b.getAttribute("data-screen-btn")); });
    });
    var scr = "home";
    try { scr = localStorage.getItem("p0screen") || "home"; } catch (e) {}
    switchScreen(scr);

    // per-frame toggles (visibility of each button is mode-scoped via CSS)
    document.querySelectorAll("[data-toggle]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        var kind = btn.getAttribute("data-toggle");
        var frame = btn.closest(".frame-wrap");
        if (!frame) return;
        var app = frame.querySelector(".app");
        var nb = frame.querySelector(".navbar");
        var rl = frame.querySelector(".rail");
        var cx = frame.querySelector(".context");

        if (kind === "lock") {
          // Mode 1: Lock Taskbar — locked = pinned & visible; unlocking re-enables collapse/hide
          frame.classList.toggle("locked");
          var locked = frame.classList.contains("locked");
          if (locked) resetBottomBar(frame);
          btn.classList.toggle("on", locked);
        } else if (kind === "collapse") {
          // Mode 1 (unlocked only): expanded → collapsed (mini dock) → hidden → expanded
          if (frame.classList.contains("locked") || !nb) return;
          if (!nb.classList.contains("b-collapse") && !nb.classList.contains("b-hidden")) {
            nb.classList.add("b-collapse");
          } else if (nb.classList.contains("b-collapse")) {
            nb.classList.remove("b-collapse");
            nb.classList.add("b-hidden");
            if (app) app.classList.add("bar-hidden");
          } else {
            resetBottomBar(frame);
          }
          btn.classList.toggle("on", nb.classList.contains("b-collapse") || nb.classList.contains("b-hidden"));
        } else if (kind === "recall") {
          // Mode 1: clear recall affordance after hiding
          resetBottomBar(frame);
        } else if (kind === "expand") {
          // Mode 2: primary sidebar collapse/expand (user control)
          if (rl) rl.classList.toggle("r-expand");
          btn.classList.toggle("on");
        } else if (kind === "drawer") {
          if (app) app.classList.toggle("drawer-open");
          btn.classList.toggle("on");
        } else if (kind === "secondary") {
          // Mode 2/3: optional secondary sidebar show/hide — no destination change
          if (cx) cx.classList.toggle("t-ctx");
          btn.classList.toggle("on");
        } else if (kind === "sec-collapse") {
          // Mode 2: independent collapse/expand of the secondary
          if (!cx) return;
          if (!cx.classList.contains("t-ctx")) {
            cx.classList.add("t-ctx");
            var sb = frame.querySelector('[data-toggle="secondary"]');
            if (sb) sb.classList.add("on");
          }
          cx.classList.toggle("s-collapse");
          btn.classList.toggle("on");
        }
      });
    });
  });
})();
