package com.example.presentation.ui.format

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.example.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * ============================================================================
 * APP DISPLAY FORMAT — the ONE centralized display-formatting layer
 * (Phase 3 — D-16 / OD-06)
 * ============================================================================
 *
 * THE POLICY (binding, D-16 / OD-06): formatting is DISPLAY-ONLY.
 *   - Numbers follow the DISPLAY locale's default numbering system (no
 *     independent numeral selector in this phase — the decision text says
 *     "numbers follow the display locale default").
 *   - Dates render per display locale (Gregorian with localized names) —
 *     the stored epoch/millis value and its temporal meaning NEVER change.
 *   - Time follows the DEVICE 12/24-hour setting ([use24Hour] — resolved
 *     from `DateFormat.is24HourFormat` at the Compose boundary).
 *   - Currencies display with their EXPLICIT ISO code (USD/EUR/SDG) — no
 *     rate conversion, no mixing, no symbol guessing; the D-FIW-4 guards
 *     (actual-vs-estimated, currency isolation, grouping keys) are NOT
 *     touched because formatting never feeds computation.
 *   - Null/UNKNOWN values render a localized placeholder — NEVER a
 *     fabricated zero (the honest-display rule).
 *   - Technical identifiers, file names, paths, protocol values and model
 *     output NEVER pass through this layer — they render as stored.
 *
 * ARCHITECTURE: the pure functions live in [AppDisplayFormatters] (explicit
 * [Locale] + [use24Hour] parameters — JVM-testable without Android), and
 * the @Composable helpers below are the ONE production seam: they read the
 * effective app display locale from [LocalAppDisplayLocale] (provided once
 * by the shell from [com.example.domain.core.ui.AppLocaleResolver] — the
 * locale strings actually RENDER in) and the device 12/24 setting from the
 * local context. Wave-touched screens call the helpers instead of raw
 * `SimpleDateFormat(...)`/`String.format` patterns (the mixed
 * `Locale.US`/`Locale.ENGLISH`/`Locale.getDefault` usage BILINGUAL audit
 * R-L6 flagged).
 */

/**
 * The effective app DISPLAY locale — provided ONCE by the shell
 * (MainActivity) from the same [com.example.domain.core.ui.AppLocaleResolver]
 * computation that drives the layout direction, so numbers/dates/currency
 * always agree with the language the strings render in (never the raw
 * device locale when the app falls back to the Arabic default).
 */
val LocalAppDisplayLocale = androidx.compose.runtime.staticCompositionLocalOf { Locale.US }

/**
 * Pure display formatters — every function takes the display locale (and
 * for time, the resolved device 12/24 flag) EXPLICITLY, returns null for
 * null input (the caller renders the localized unknown-placeholder), and
 * never mutates anything but the rendered text.
 *
 * Date/time patterns come from
 * [android.text.format.DateFormat.getBestDateTimePattern] (the canonical
 * locale-skeleton resolver — localized field order and names per locale,
 * Gregorian calendar for both supported locales).
 */
object AppDisplayFormatters {

    // ------------------------------------------------------------------
    // Numbers
    // ------------------------------------------------------------------

    /** Integer per the locale's default numbering system; null → null. */
    fun formatInt(value: Long?, locale: Locale): String? {
        if (value == null) return null
        val nf = java.text.NumberFormat.getIntegerInstance(locale)
        nf.isGroupingUsed = true
        return nf.format(value)
    }

    /**
     * Decimal with explicit fraction digits (defaults mirror the budget
     * micro-unit scale: 2) — explicit digits avoid float-digit drift
     * between screens; grouping per locale; null → null.
     */
    fun formatDecimal(value: Double?, locale: Locale, fractionDigits: Int = 2): String? {
        if (value == null) return null
        val nf = java.text.NumberFormat.getNumberInstance(locale)
        nf.minimumFractionDigits = fractionDigits
        nf.maximumFractionDigits = fractionDigits
        return nf.format(value)
    }

    /** Percentage from a 0..1 fraction (0.123 → 12.3%); null → null. */
    fun formatPercent(fraction: Double?, locale: Locale, fractionDigits: Int = 1): String? {
        if (fraction == null) return null
        val nf = java.text.NumberFormat.getPercentInstance(locale)
        nf.maximumFractionDigits = fractionDigits
        nf.minimumFractionDigits = 0
        return nf.format(fraction)
    }

    // ------------------------------------------------------------------
    // Currency (explicit ISO code — no conversion, no symbol guessing)
    // ------------------------------------------------------------------

    /**
     * A micro-unit amount (1e-6 majors, the budget ledger scale) with its
     * EXPLICIT currency code: "USD 12.34". The code is a protocol
     * identifier — never translated, never converted, never mixed. Two
     * decimal places = the established ledger display scale; null → null.
     *
     * BigDecimal keeps the SIGN honest for negative micro amounts: the
     * naive whole+fraction integer split silently dropped the sign for
     * values between -1.00 and 0 (a display-only fix — the stored ledger
     * value was always correct; only the rendered text lost the minus).
     */
    fun formatMicroUnits(microUnits: Long?, currencyCode: String, locale: Locale): String? {
        if (microUnits == null) return null
        val amount = java.math.BigDecimal(microUnits)
            .movePointLeft(6)
            .setScale(2, java.math.RoundingMode.HALF_UP)
        val nf = java.text.DecimalFormat.getNumberInstance(locale) as java.text.DecimalFormat
        nf.minimumFractionDigits = 2
        nf.maximumFractionDigits = 2
        nf.isGroupingUsed = true
        val amountText = nf.format(amount)
        return "$currencyCode $amountText"
    }

    // ------------------------------------------------------------------
    // Dates / times (device 12/24 respected; Gregorian per locale)
    // ------------------------------------------------------------------

    private fun patternFor(locale: Locale, skeleton: String): String =
        android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton)

    /** Localized date only; null → null. */
    fun formatDate(epochMillis: Long?, locale: Locale): String? {
        if (epochMillis == null) return null
        return SimpleDateFormat(patternFor(locale, "yMMMd"), locale)
            .format(Date(epochMillis))
    }

    /** Localized time only, respecting the device 12/24 setting; null → null. */
    fun formatTime(epochMillis: Long?, locale: Locale, use24Hour: Boolean): String? {
        if (epochMillis == null) return null
        val skeleton = if (use24Hour) "Hm" else "hm"
        return SimpleDateFormat(patternFor(locale, skeleton), locale)
            .format(Date(epochMillis))
    }

    /**
     * Localized time WITH SECONDS, device 12/24 respected; null → null.
     * TL-05: the unified activity feed's trace-row timestamp (previously a
     * hard-coded SimpleDateFormat("HH:mm:ss", Locale.ENGLISH)) — display
     * formatting ONLY (locale digits + the device clock convention), never
     * any persistent identifier (those keep their own invariant formats).
     */
    fun formatTimeWithSeconds(epochMillis: Long?, locale: Locale, use24Hour: Boolean): String? {
        if (epochMillis == null) return null
        val skeleton = if (use24Hour) "Hms" else "hms"
        return SimpleDateFormat(patternFor(locale, skeleton), locale)
            .format(Date(epochMillis))
    }

    /** Localized date + time combined, device 12/24 respected; null → null. */
    fun formatDateTime(epochMillis: Long?, locale: Locale, use24Hour: Boolean): String? {
        if (epochMillis == null) return null
        val skeleton = if (use24Hour) "yMMMdHm" else "yMMMdhm"
        return SimpleDateFormat(patternFor(locale, skeleton), locale)
            .format(Date(epochMillis))
    }

    // ------------------------------------------------------------------
    // File sizes (localized units join the number at the Compose seam)
    // ------------------------------------------------------------------

    /**
     * The number of a file-size display (locale digits + grouping).
     *
     * The number DIVIDES by the SAME binary threshold the tier picks
     * ([fileSizeUnitTier]) — every tier entry boundary (1024 B, 1,048,576
     * B, 1,073,741,824 B) renders 1 of its unit: 1024 bytes = "1" KB,
     * 1,048,576 bytes = "1" MB. The KB tier was a REAL bug before the
     * fix: the tier classified 1024..1,048,575 bytes as KB while this
     * formatter fell into the raw-byte `else` branch and rendered the
     * un-divided byte count under a "KB" unit label.
     */
    fun formatFileSizeNumber(bytes: Long, locale: Locale): String {
        val value = when {
            bytes >= 1_073_741_824 -> bytes / 1_073_741_824.0
            bytes >= 1_048_576 -> bytes / 1_048_576.0
            bytes >= 1024 -> bytes / 1024.0
            else -> bytes.toDouble()
        }
        val digits = when {
            bytes >= 1024 -> 1
            else -> 0
        }
        val nf = java.text.NumberFormat.getNumberInstance(locale)
        nf.maximumFractionDigits = digits
        nf.minimumFractionDigits = 0
        return nf.format(value)
    }

    /** The unit tier of a file-size display (0=b 1=kb 2=mb 3=gb resource key). */
    fun fileSizeUnitTier(bytes: Long): Int = when {
        bytes >= 1_073_741_824 -> 3
        bytes >= 1_048_576 -> 2
        bytes >= 1024 -> 1
        else -> 0
    }
}

// ---------------------------------------------------------------------------
// Compose seam — the ONE production API screens call
// ---------------------------------------------------------------------------

/** The effective app display locale (provided by the shell). */
@Composable
fun appDisplayLocale(): Locale = LocalAppDisplayLocale.current

/** The device 12/24-hour setting, resolved once per composition. */
@Composable
private fun rememberIs24Hour(): Boolean {
    val context = LocalContext.current
    return remember { android.text.format.DateFormat.is24HourFormat(context) }
}

/** Integer display; null renders the localized unknown placeholder. */
@Composable
fun displayInt(value: Long?): String =
    AppDisplayFormatters.formatInt(value, appDisplayLocale())
        ?: stringResource(R.string.value_unknown)

/** Decimal display (2 fraction digits by default); null → unknown. */
@Composable
fun displayDecimal(value: Double?, fractionDigits: Int = 2): String =
    AppDisplayFormatters.formatDecimal(value, appDisplayLocale(), fractionDigits)
        ?: stringResource(R.string.value_unknown)

/** Percent display from a 0..1 fraction; null → unknown. */
@Composable
fun displayPercent(fraction: Double?, fractionDigits: Int = 1): String =
    AppDisplayFormatters.formatPercent(fraction, appDisplayLocale(), fractionDigits)
        ?: stringResource(R.string.value_unknown)

/** Explicit-code currency display (micro units); null → unknown. */
@Composable
fun displayMicroCurrency(microUnits: Long?, currencyCode: String): String =
    AppDisplayFormatters.formatMicroUnits(microUnits, currencyCode, appDisplayLocale())
        ?: stringResource(R.string.value_unknown)

/** Localized date; null → unknown. */
@Composable
fun displayDate(epochMillis: Long?): String =
    AppDisplayFormatters.formatDate(epochMillis, appDisplayLocale())
        ?: stringResource(R.string.value_unknown)

/** Localized time (device 12/24); null → unknown. */
@Composable
fun displayTime(epochMillis: Long?): String =
    AppDisplayFormatters.formatTime(epochMillis, appDisplayLocale(), rememberIs24Hour())
        ?: stringResource(R.string.value_unknown)

/** Localized time WITH SECONDS (device 12/24) — the TL-05 trace-row stamp. */
@Composable
fun displayTimeWithSeconds(epochMillis: Long?): String =
    AppDisplayFormatters.formatTimeWithSeconds(epochMillis, appDisplayLocale(), rememberIs24Hour())
        ?: stringResource(R.string.value_unknown)

/** Localized date+time (device 12/24); null → unknown. */
@Composable
fun displayDateTime(epochMillis: Long?): String =
    AppDisplayFormatters.formatDateTime(epochMillis, appDisplayLocale(), rememberIs24Hour())
        ?: stringResource(R.string.value_unknown)

/** File-size display with the localized unit; null → unknown. */
@Composable
fun displayFileSize(bytes: Long?): String {
    if (bytes == null) return stringResource(R.string.value_unknown)
    val locale = appDisplayLocale()
    val number = AppDisplayFormatters.formatFileSizeNumber(bytes, locale)
    return when (AppDisplayFormatters.fileSizeUnitTier(bytes)) {
        3 -> stringResource(R.string.file_size_unit_gb, number)
        2 -> stringResource(R.string.file_size_unit_mb, number)
        1 -> stringResource(R.string.file_size_unit_kb, number)
        else -> stringResource(R.string.file_size_unit_b, number)
    }
}
