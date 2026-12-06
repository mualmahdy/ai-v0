/* AI-V0 Phase 0 mockups — tiny vanilla interactivity.
   Language toggle (AR/EN + dir), alternative switcher (A-E), screen
   tabs, collapse/drawer/context toggles, shared template cloning.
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

    // alternative switching (A-E) — one body class at a time
    document.querySelectorAll(".alt-btn").forEach(function (b) {
      b.addEventListener("click", function () {
        var k = b.getAttribute("data-alt");
        document.body.className = "alt-" + k;
        document.querySelectorAll(".alt-btn").forEach(function (x) {
          x.classList.toggle("on", x === b);
        });
        try { localStorage.setItem("p0alt", k); } catch (e) {}
      });
    });
    try {
      var savedAlt = localStorage.getItem("p0alt");
      if (savedAlt && document.querySelector('.alt-btn[data-alt="' + savedAlt + '"]')) {
        document.querySelector('.alt-btn[data-alt="' + savedAlt + '"]').click();
      }
    } catch (e) {}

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

    // per-frame toggles: collapse (B), drawer (C/D phones), context (D/E)
    document.querySelectorAll("[data-toggle]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        var kind = btn.getAttribute("data-toggle");
        var frame = btn.closest(".frame-wrap");
        if (!frame) return;
        if (kind === "collapse") {
          var nb = frame.querySelector(".navbar");
          if (nb) nb.classList.toggle("b-collapse");
          btn.classList.toggle("on");
        } else if (kind === "expand") {
          var rl = frame.querySelector(".rail");
          if (rl) rl.classList.toggle("r-expand");
          btn.classList.toggle("on");
        } else if (kind === "drawer") {
          var app = frame.querySelector(".app");
          if (app) app.classList.toggle("drawer-open");
          btn.classList.toggle("on");
        } else if (kind === "context") {
          var cx = frame.querySelector(".context");
          if (cx) cx.classList.toggle("t-ctx");
          btn.classList.toggle("on");
        }
      });
    });
  });
})();
