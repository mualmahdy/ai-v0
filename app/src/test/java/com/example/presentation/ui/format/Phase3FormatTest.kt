package com.example.presentation.ui.format

import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale
import java.util.TimeZone

/**
 * ============================================================================
 * Phase3FormatTest — the centralized display-formatting layer (D-16 / OD-06)
 * ============================================================================
 *
 * Pins [AppDisplayFormatters] — the PURE core of the formatting layer — over
 * explicit locales (the production @Composable seam feeds it the effective
 * app display locale from LocalAppDisplayLocale):
 *
 *  - DISPLAY-ONLY (OD-06): every formatter takes the locale EXPLICITLY and
 *    returns null for null input (the Compose seam then renders the localized
 *    unknown placeholder — never a fabricated zero; pinned in
 *    Phase3BilingualStringsTest);
 *  - numbers follow the display locale's default numbering system (en ->
 *    Western digits + "," grouping; ar -> the Arabic-Indic digits);
 *  - dates render Gregorian per display locale; time follows the EXPLICIT
 *    12/24 parameter (the production seam resolves it from the device's
 *    DateFormat.is24HourFormat);
 *  - currencies display with their EXPLICIT ISO code — no conversion, no
 *    symbol guessing, no mixing (the D-FIW-4 guard untouched);
 *  - the negative-sign honesty fix: micro amounts between -1.00 and 0 keep
 *    their minus sign via BigDecimal (the naive integer split lost it).
 */
@RunWith(RobolectricTestRunner::class)
class Phase3FormatTest {

    companion object {
        // SimpleDateFormat uses the JVM default zone: pin UTC so the fixed
        // epoch's rendered time is deterministic in every environment, and
        // restore it afterwards (other suites share the gradle test JVM).
        private lateinit var originalTz: TimeZone

        @JvmStatic
        @BeforeClass
        fun pinUtc() {
            originalTz = TimeZone.getDefault()
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        }

        @JvmStatic
        @AfterClass
        fun restoreTz() {
            TimeZone.setDefault(originalTz)
        }

        /** 2026-01-15T14:30:00Z — a fixed epoch with an unambiguous time. */
        val FIXED_INSTANT: Long =
            LocalDateTime.of(2026, 1, 15, 14, 30, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

        val EN = Locale("en")
        val AR = Locale("ar")
    }

    // ------------------------------------------------------------------
    // 1. The null contract (the honest-display rule): every pure formatter
    //    returns null for null — the seam renders the localized placeholder
    // ------------------------------------------------------------------

    @Test
    fun `every formatter returns null for null input - never a fabricated zero`() {
        assertNull(AppDisplayFormatters.formatInt(null, EN))
        assertNull(AppDisplayFormatters.formatDecimal(null, EN))
        assertNull(AppDisplayFormatters.formatPercent(null, EN))
        assertNull(AppDisplayFormatters.formatMicroUnits(null, "USD", EN))
        assertNull(AppDisplayFormatters.formatDate(null, EN))
        assertNull(AppDisplayFormatters.formatTime(null, EN, use24Hour = true))
        assertNull(AppDisplayFormatters.formatDateTime(null, EN, use24Hour = true))
    }

    // ------------------------------------------------------------------
    // 2. Numbers follow the display locale's default numbering system
    // ------------------------------------------------------------------

    @Test
    fun `integers group per the locale - Western digits and comma grouping in English`() {
        assertEquals("1,234,567", AppDisplayFormatters.formatInt(1_234_567L, EN))
    }

    @Test
    fun `integers in Arabic use the Arabic-Indic digits - not the raw value`() {
        val formatted = AppDisplayFormatters.formatInt(1_234_567L, AR)
        assertNotNull(formatted)
        // The ar locale's default numbering system is Arabic-Indic.
        assertTrue(
            "expected Arabic-Indic digits, got: $formatted",
            formatted!!.any { it in '\u0660'.. '\u0669' }
        )
    }

    @Test
    fun `decimals carry the explicit fraction digits`() {
        assertEquals("1,234.57", AppDisplayFormatters.formatDecimal(1234.567, EN, fractionDigits = 2))
        assertEquals("1,234.6", AppDisplayFormatters.formatDecimal(1234.567, EN, fractionDigits = 1))
    }

    @Test
    fun `percentages render from a 0-1 fraction`() {
        assertEquals("12.3%", AppDisplayFormatters.formatPercent(0.123, EN))
        assertEquals("100%", AppDisplayFormatters.formatPercent(1.0, EN))
    }

    // ------------------------------------------------------------------
    // 3. Currency: EXPLICIT ISO code, no conversion, no mixing (D-FIW-4
    //    untouched), and the BigDecimal negative-sign honesty fix
    // ------------------------------------------------------------------

    @Test
    fun `micro amounts display with their EXPLICIT ISO code`() {
        assertEquals("USD 12.34", AppDisplayFormatters.formatMicroUnits(12_340_000L, "USD", EN))
        assertEquals("SDG 5.00", AppDisplayFormatters.formatMicroUnits(5_000_000L, "SDG", EN))
        assertEquals("EUR 2.50", AppDisplayFormatters.formatMicroUnits(2_500_000L, "EUR", EN))
    }

    @Test
    fun `micro amounts group whole majors per locale`() {
        assertEquals("USD 1,234.57", AppDisplayFormatters.formatMicroUnits(1_234_567_890L, "USD", EN))
    }

    @Test
    fun `a NEGATIVE micro amount between -1 and 0 keeps its minus sign (the honesty fix)`() {
        // -500,000 micro units = -0.50 majors: the naive whole+fraction
        // integer split silently dropped the sign for this range; the
        // BigDecimal path keeps it.
        assertEquals("USD -0.50", AppDisplayFormatters.formatMicroUnits(-500_000L, "USD", EN))
    }

    @Test
    fun `a fully negative micro amount keeps its minus sign`() {
        assertEquals("USD -12.34", AppDisplayFormatters.formatMicroUnits(-12_340_000L, "USD", EN))
    }

    @Test
    fun `zero renders as zero - honest zero, never the unknown placeholder`() {
        assertEquals("USD 0.00", AppDisplayFormatters.formatMicroUnits(0L, "USD", EN))
    }

    // ------------------------------------------------------------------
    // 4. Dates and times: display locale + explicit 12/24 (the seam
    //    resolves the device's preference)
    // ------------------------------------------------------------------

    @Test
    fun `dates render Gregorian per the display locale`() {
        val en = AppDisplayFormatters.formatDate(FIXED_INSTANT, EN)
        assertNotNull(en)
        assertTrue("expected the localized date to name the year, got: $en", en!!.contains("2026"))
        assertTrue("expected the localized date to name the month, got: $en", en.contains("Jan"))
    }

    @Test
    fun `the 24-hour parameter renders 14-30 without a period`() {
        val en = AppDisplayFormatters.formatTime(FIXED_INSTANT, EN, use24Hour = true)
        assertNotNull(en)
        assertTrue("expected 14:30 in 24-hour English, got: $en", en!!.contains("14:30"))
        assertFalse(en.contains("PM"))
        assertFalse(en.contains("AM"))
    }

    @Test
    fun `the 12-hour parameter renders 2-30 PM`() {
        val en = AppDisplayFormatters.formatTime(FIXED_INSTANT, EN, use24Hour = false)
        assertNotNull(en)
        assertTrue("expected 2:30 PM in 12-hour English, got: $en", en!!.contains("2:30"))
        assertTrue("expected the AM-PM marker, got: $en", en.contains("PM"))
    }

    @Test
    fun `the combined date-time respects the 12-24 parameter`() {
        val en24 = AppDisplayFormatters.formatDateTime(FIXED_INSTANT, EN, use24Hour = true)
        assertNotNull(en24)
        assertTrue(en24!!.contains("14:30"))
        assertFalse(en24.contains("PM"))
        val en12 = AppDisplayFormatters.formatDateTime(FIXED_INSTANT, EN, use24Hour = false)
        assertNotNull(en12)
        assertTrue(en12!!.contains("PM"))
    }

    @Test
    fun `the Arabic date is localized - not the English rendering`() {
        val en = AppDisplayFormatters.formatDate(FIXED_INSTANT, EN)!!
        val ar = AppDisplayFormatters.formatDate(FIXED_INSTANT, AR)!!
        assertFalse("the ar rendering must not equal the en rendering", en == ar)
        assertTrue(ar.isNotEmpty())
    }

    // ------------------------------------------------------------------
    // 5. File sizes (the localized units join the number at the Compose
    //    seam — the pure parts are pinned here)
    // ------------------------------------------------------------------

    @Test
    fun `file-size numbers pick the right tier and fraction digits`() {
        assertEquals("500", AppDisplayFormatters.formatFileSizeNumber(500L, EN))
        assertEquals("1.5", AppDisplayFormatters.formatFileSizeNumber(1_572_864L, EN))
        assertEquals("2", AppDisplayFormatters.formatFileSizeNumber(2_147_483_648L, EN))
    }

    @Test
    fun `the KB tier boundary divides by 1024 - 1024 bytes render 1 KB not the raw byte count`() {
        // The regression this pins: 1024..1,048,575 bytes were tier=KB but
        // the number fell into the raw-byte else-branch ("1,024 KB").
        assertEquals("1", AppDisplayFormatters.formatFileSizeNumber(1024L, EN))
        assertEquals("1.5", AppDisplayFormatters.formatFileSizeNumber(1536L, EN))
        // The LAST KB value (1,048,575 B = 1,023.999 KB) groups as 1,024.
        assertEquals("1,024", AppDisplayFormatters.formatFileSizeNumber(1_048_575L, EN))
        // The byte tier itself stays the raw count.
        assertEquals("1,023", AppDisplayFormatters.formatFileSizeNumber(1023L, EN))
    }

    @Test
    fun `the MB and GB tier entries render 1 of their unit`() {
        assertEquals("1", AppDisplayFormatters.formatFileSizeNumber(1_048_576L, EN))
        assertEquals("1", AppDisplayFormatters.formatFileSizeNumber(1_073_741_824L, EN))
    }

    @Test
    fun `the KB tier number follows the display locale's numbering system`() {
        val formatted = AppDisplayFormatters.formatFileSizeNumber(1536L, AR)
        assertTrue(
            "expected Arabic-Indic digits in the ar rendering, got: $formatted",
            formatted.any { it in '\u0660'.. '\u0669' }
        )
    }

    @Test
    fun `file-size unit tiers follow the binary thresholds`() {
        assertEquals(0, AppDisplayFormatters.fileSizeUnitTier(0L))
        assertEquals(0, AppDisplayFormatters.fileSizeUnitTier(1023L))
        assertEquals(1, AppDisplayFormatters.fileSizeUnitTier(1024L))
        assertEquals(1, AppDisplayFormatters.fileSizeUnitTier(1_048_575L))
        assertEquals(2, AppDisplayFormatters.fileSizeUnitTier(1_048_576L))
        assertEquals(2, AppDisplayFormatters.fileSizeUnitTier(1_073_741_823L))
        assertEquals(3, AppDisplayFormatters.fileSizeUnitTier(1_073_741_824L))
    }

    @Test
    fun `formatting is display-only - repeated calls never mutate shared state`() {
        // The layer holds no mutable state: the same inputs format the same
        // way twice (no shared SimpleDateFormat/NumberFormat instance).
        assertEquals(
            AppDisplayFormatters.formatInt(1_234_567L, EN),
            AppDisplayFormatters.formatInt(1_234_567L, EN)
        )
        assertEquals(
            AppDisplayFormatters.formatMicroUnits(12_340_000L, "USD", EN),
            AppDisplayFormatters.formatMicroUnits(12_340_000L, "USD", EN)
        )
    }
}
