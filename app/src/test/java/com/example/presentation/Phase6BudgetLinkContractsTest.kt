package com.example.presentation

import com.example.presentation.ui.format.DateInput
import com.example.presentation.ui.navigation.WorkspaceRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ============================================================================
 * Phase6BudgetLinkContractsTest — the P6-LINK typed surface contracts (§7)
 * ============================================================================
 * The typed route builders + the human date-field parser, as pure JVM tests:
 *  - plain `budget` stays the EXACT route every existing caller navigates
 *    with (no back-stack behavior change for a bare link);
 *  - the typed deep link carries ONLY the non-null facts it was given;
 *  - a deep link through the coordinator's plain `navigate()` matches the
 *    pattern (the base route is a PREFIX-QUERY form — the optional args
 *    never break the plain string);
 *  - DateInput parses yyyy-MM-dd to epoch-ms and REJECTS garbage visibly
 *    (null), with blank = the caller's documented semantics.
 */
class Phase6BudgetLinkContractsTest {

    @Test
    fun `a bare budget link is the exact existing route string`() {
        assertEquals("budget", WorkspaceRoutes.budget())
    }

    @Test
    fun `the typed tab deep link carries only its facts`() {
        assertEquals(
            "budget?tab=providers",
            WorkspaceRoutes.budget(tab = WorkspaceRoutes.BudgetTab.PROVIDERS)
        )
        assertEquals(
            "budget?tab=pricing&providerId=openai&modelId=gpt-offering",
            WorkspaceRoutes.budget(
                tab = WorkspaceRoutes.BudgetTab.PRICING,
                providerId = "openai",
                modelId = "gpt-offering"
            )
        )
    }

    @Test
    fun `the identity deep link routes to the providers section`() {
        assertEquals(
            "budget?providerId=openai&serviceId=svc&resourceId=res&modelId=off",
            WorkspaceRoutes.budget(
                providerId = "openai",
                serviceId = "svc",
                resourceId = "res",
                modelId = "off"
            )
        )
    }

    @Test
    fun `the providers focus link stays a query form over the bare route`() {
        assertEquals("providers", WorkspaceRoutes.providers())
        assertEquals(
            "providers?focusResourceId=res-1",
            WorkspaceRoutes.providers(focusResourceId = "res-1")
        )
    }

    @Test
    fun `date input parses iso dates and rejects garbage honestly`() {
        val parsed = DateInput.parseToEpochMs("2026-12-31")
        // 2026-12-31T00:00Z as epoch-ms.
        assertEquals(1798675200000L, parsed)
        assertNull("garbage never coerces", DateInput.parseToEpochMs("31/12/2026"))
        assertNull("partial input is invalid", DateInput.parseToEpochMs("2026-13"))
        assertNull("blank is the caller's semantics, never an error", DateInput.parseToEpochMs("  "))
    }

    @Test
    fun `the budget tabs keep the five contract sections`() {
        assertEquals(5, WorkspaceRoutes.BudgetTab.entries.size)
        assertTrue(WorkspaceRoutes.BudgetTab.entries.contains(WorkspaceRoutes.BudgetTab.OVERVIEW))
        assertTrue(WorkspaceRoutes.BudgetTab.entries.contains(WorkspaceRoutes.BudgetTab.LEDGER))
    }
}
