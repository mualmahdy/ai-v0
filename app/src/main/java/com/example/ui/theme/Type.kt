package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * ============================================================================
 * Smart-workspace typography — bilingual (Arabic/English) scalable scale
 * (Phase 3 — Design & Language Foundations; font policy D-16 / OD-06)
 * ============================================================================
 *
 * FONT POLICY (binding decision, D-16): the scale ships with
 * [FontFamily.Default] — the SYSTEM family. On Android it renders Latin
 * text through Roboto and Arabic text through Noto Sans Arabic via the
 * platform's per-locale fallback, which is exactly the "one family, two
 * scripts" arrangement the spec asks for WITHOUT bundling any external
 * font. An embedded family may only replace this if real-device visual
 * inspection proves a problem the default font cannot handle (the D-16
 * reopen condition — not a preference).
 *
 * BILINGUAL SCALABILITY: [workspaceTypography] is a BUILDER parameterized
 * by the effective display locale, so a later phase can tune per-script
 * details (e.g. an Arabic line-height lift) from ONE place without
 * touching any screen. Today BOTH supported locales resolve to the SAME
 * measured scale — the values below are the app's existing, shipped
 * visual identity and are intentionally NOT redesigned in Phase 3 (this
 * phase unifies tokens; it does not re-skin the app).
 *
 * ACCESSIBILITY: every size is in `sp` (scales with the user's font-size
 * preference — the 1.3x/1.5x acceptance criterion rides on this), and
 * every style pairs an explicit line-height so enlarged text keeps its
 * rhythm. Letter-spacing stays at or below 0.5sp so Arabic ligature
 * shaping never breaks (values are shared by both scripts).
 */

/**
 * Builds the app Typography for the given effective display locale
 * (null = system default). Reserved per-script tuning seam: both supported
 * locales are intentionally identical today; a later phase tunes from THIS
 * one place (D-16 reopen conditions), never per-screen.
 */
fun workspaceTypography(effectiveLocale: Locale? = null): Typography {
    // No per-locale variation yet (see policy note above). The parameter is
    // the documented, single extension point for future per-script tuning.
    return Typography(
        headlineLarge = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Bold,
            fontSize = 32.sp,
            lineHeight = 40.sp,
            letterSpacing = 0.sp
        ),
        headlineMedium = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Bold,
            fontSize = 28.sp,
            lineHeight = 36.sp,
            letterSpacing = 0.sp
        ),
        headlineSmall = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Bold,
            fontSize = 24.sp,
            lineHeight = 32.sp,
            letterSpacing = 0.sp
        ),
        titleLarge = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.SemiBold,
            fontSize = 20.sp,
            lineHeight = 28.sp,
            letterSpacing = 0.sp
        ),
        titleMedium = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.1.sp
        ),
        titleSmall = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.1.sp
        ),
        bodyLarge = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
            lineHeight = 26.sp,
            letterSpacing = 0.3.sp
        ),
        bodyMedium = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 22.sp,
            letterSpacing = 0.2.sp
        ),
        bodySmall = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            letterSpacing = 0.2.sp
        ),
        labelLarge = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.1.sp
        ),
        labelMedium = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.4.sp
        ),
        labelSmall = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.5.sp
        )
    )
}

/** The shipped default scale (system font family; see D-16). */
val Typography = workspaceTypography()
