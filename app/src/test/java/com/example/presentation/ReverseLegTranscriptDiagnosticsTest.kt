package com.example.presentation

import android.content.Context
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.AiV0Application
import com.example.MainActivity
import com.example.domain.core.ui.AppLanguagePreference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ============================================================================
 * ReverseLegTranscriptDiagnosticsTest — the on-JVM diagnostic twin of the
 * DEVICE failure TN-13 AR→EN (timelineMarkerCount == 0 after the switch).
 * ============================================================================
 *
 * THE ADJUDICATED ROOT (the a938a7e cycle's settle-gate timeout + its
 * four-point DIAG evidence): the state was NEVER lost — the session row,
 * the turn row, the title, the retained StudioViewModel and the nav back
 * stack all survived the framework's per-app locale relaunch (the
 * bound-session/bound-turn-row reads held == 1 at points A/B/C, and the
 * marker text stayed on screen through the header's TITLE echo). What
 * failed was the MEASUREMENT'S COMPOSED FOLD: the CI environment has no
 * LLM, so the kernel answers the sent marker with the long Arabic
 * ASK_USER message; that tall answer entry becomes the timeline's LAST
 * item, the follow-scroll pins its bottom to the viewport bottom (with
 * the IME up at the send, the timeline viewport is a fraction of the
 * 640dp screen), the marker's USER entry is pushed entirely ABOVE the
 * composed region, and the rememberSaveable-restored list position
 * preserves that fold on return — DIAG-A-rev: timelineEntryIds ==
 * asst_…_1 ONLY, positions == [chat_header] only, while the FORWARD leg
 * (the same journey, the same Arabic answer) composed both entries and
 * counted 1. The count reads only COMPOSED semantics — the fix is the
 * fold discipline the repo already applies to the Settings title
 * (awaitRestoredSettingsIn scrolls the category back into the composed
 * region first): scroll the conversation_timeline TO THE MARKER, then
 * count. The twin below runs the SAME gate (scroll-to-marker + three
 * consecutive holds) as the device suite.
 *
 * PURPOSE (the mandated diagnosis, on the JVM channel whose recreation
 * actually re-resolves the resources — the compat path, controller write +
 * caller-side recreate): this suite reproduces the DEVICE reverse-leg
 * journey and measures the state at the FOUR mandated points:
 *
 *  A. right after the message send, before leaving the studio;
 *  B. after the turn is durably persisted (bounded DB wait), before the
 *     language settings are opened;
 *  C. after the AR→EN switch lands (the restored settings screen);
 *  D. after pressing back to the restored studio.
 *
 * At every point it records: the workspace/project scope, the durable
 * session count, the active session's title, the session-bound turn rows,
 * the timeline-scoped marker count, and the marker's every on-screen
 * position with its ancestor chain of TestTags. It uses the DEVICE
 * suite's own assertions verbatim (timeline-scoped count == 1, durable
 * turn == 1) — never weaker ones.
 *
 * The CI emulator's default AVD (no profile pinned in e2e-device.yml) is a
 * compact ~320dp phone; the qualifiers here mirror that compact shape so
 * the composed-fold behavior matches the device channel.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], qualifiers = "w320dp-h640dp")
class ReverseLegTranscriptDiagnosticsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun app(): AiV0Application =
        ApplicationProvider.getApplicationContext<Context>() as AiV0Application

    private fun awaitShellBoot() {
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            "the app must boot past the failure gate",
            composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isEmpty()
        )
    }

    private fun switchLanguage(preference: AppLanguagePreference) {
        val mustRecreate = runBlocking { app().appLanguageController.applyPreference(preference) }
        assertTrue("the compat path must demand the caller-side recreation", mustRecreate)
        composeRule.activityRule.scenario.recreate()
    }

    // ---- the durable truth, scoped to the ACTIVE workspace/project -------
    private fun durableSessionCount(): Int = runBlocking {
        val container = app().appContainer
        val wsId = container.workspaceRuntimeService.awaitActiveWorkspaceId(timeoutMs = 90_000)
            ?: error("workspace runtime never became active")
        val ws = container.workspaceRuntimeService.activeWorkspace.value
            ?: error("active workspace mirror missing")
        container.database.conversationSessionDao()
            .forWorkspaceAndProjectOnce(wsId, ws.activeProjectId.takeIf { it > 0L })
            .size
    }

    private fun durableTurnMarkerCount(marker: String): Int = runBlocking {
        val container = app().appContainer
        val wsId = container.workspaceRuntimeService.awaitActiveWorkspaceId(timeoutMs = 90_000)
            ?: error("workspace runtime never became active")
        val ws = container.workspaceRuntimeService.activeWorkspace.value
            ?: error("active workspace mirror missing")
        val sessions = container.database.conversationSessionDao()
            .forWorkspaceAndProjectOnce(wsId, ws.activeProjectId.takeIf { it > 0L })
        val turnDao = container.database.conversationTurnDao()
        sessions.sumOf { session ->
            turnDao.forSessionOnce(session.sessionId)
                .count { it.prompt == marker }
        }
    }

    // ---- the DEVICE suite's own timeline-scoped counter (verbatim) -------
    private fun timelineMarkerCount(marker: String): Int =
        composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().count { node ->
            generateSequence(node.parent) { it.parent }.any { ancestor ->
                ancestor.config.contains(SemanticsProperties.TestTag) &&
                    ancestor.config[SemanticsProperties.TestTag] == "conversation_timeline"
            }
        }

    /** Every on-screen marker occurrence with its TestTag ancestor chain. */
    private fun markerPositions(marker: String): List<String> =
        composeRule.onAllNodesWithText(marker, useUnmergedTree = true)
            .fetchSemanticsNodes().map { node ->
                val chain = ArrayList<String>()
                var ancestor: SemanticsNode? = node.parent
                while (ancestor != null) {
                    if (ancestor.config.contains(SemanticsProperties.TestTag)) {
                        chain.add(ancestor.config[SemanticsProperties.TestTag].toString())
                    }
                    ancestor = ancestor.parent
                }
                "text-node@[${chain.joinToString(">")}]"
            }

    /** The full diagnostic snapshot of the studio state at one point. */
    private fun studioDiagnostic(phase: String, marker: String): String = runBlocking {
        val container = app().appContainer
        val ws = container.workspaceRuntimeService.activeWorkspace.value
        val sessionDao = container.database.conversationSessionDao()
        val turnDao = container.database.conversationTurnDao()
        val sessions = ws?.let {
            sessionDao.forWorkspaceAndProjectOnce(it.id, it.activeProjectId.takeIf { p -> p > 0L })
        }.orEmpty()
        val active = sessions.firstOrNull()
        val turnRows = active?.let { turnDao.forSessionOnce(it.sessionId).size } ?: -1
        "$phase{ws=${ws?.id} project=${ws?.activeProjectId} sessions=${sessions.size} " +
            "activeTitle=${active?.title} turnRows=$turnRows " +
            "timelineCount=${timelineMarkerCount(marker)} " +
            "positions=${markerPositions(marker)}}"
    }

    private fun openSettingsFromCurrentScreen() {
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("btn_open_settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn_open_settings").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `reverse leg AR to EN keeps the marker once in the timeline and once durably`() {
        awaitShellBoot()

        // ---- Establish Arabic through the compat path (recreation #1). ----
        switchLanguage(AppLanguagePreference.ARABIC)
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty()
        }

        // ---- The reverse leg's working context: a session + a marker. ----
        val marker = "TN13 reverse marker 132"
        val sessionCountBefore = durableSessionCount()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithTag("btn_home_new_session").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("btn_home_new_session").performClick()
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("agent_studio_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("prompt_text_field").performTextInput(marker)
        composeRule.onNodeWithTag("execute_prompt_button").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().isNotEmpty()
        }

        // ---- POINT A: right after the send, before leaving the studio. ----
        println("DIAG-A ${studioDiagnostic("A", marker)}")
        val sessionCountWithJourney = durableSessionCount()
        assertEquals(
            "the Home CTA must have created exactly one new session",
            sessionCountBefore + 1, sessionCountWithJourney
        )

        // ---- POINT B: the turn is durably persisted BEFORE the switch ----
        // (a bounded wait on the DB — the exact turn row of the actual
        // session — never a Compose-text wait, never a whole-DB sweep).
        composeRule.waitUntil(timeoutMillis = 30_000) {
            durableTurnMarkerCount(marker) == 1
        }
        assertEquals(
            "the marker turn must be persisted EXACTLY ONCE before the switch",
            1, durableTurnMarkerCount(marker)
        )
        println("DIAG-B ${studioDiagnostic("B", marker)}")

        // ---- From the deep screen to the language settings. --------------
        openSettingsFromCurrentScreen()

        // ---- THE SWITCH: Arabic → English (recreation #2). ---------------
        switchLanguage(AppLanguagePreference.ENGLISH)
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("screen_settings").fetchSemanticsNodes().isNotEmpty()
        }

        // ---- POINT C: after the switch, on the restored settings. -------
        assertEquals(
            "the language switch must NOT create a new session",
            sessionCountWithJourney, durableSessionCount()
        )
        assertEquals(
            "the switch must not lose or duplicate the persisted turn",
            1, durableTurnMarkerCount(marker)
        )
        println("DIAG-C ${studioDiagnostic("C", marker)}")

        // ---- Back to the studio (the destination restoration). -----------
        androidx.test.espresso.Espresso.pressBack()
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("agent_studio_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().isNotEmpty()
        }

        // ---- THE DEVICE GATE (verbatim mechanism): the a938a7e cycle's
        // settle-gate timeout adjudicated the composed-fold root — the
        // marker's user entry can sit ABOVE the composed fold after the tall
        // ASK_USER answer entry (the count reads only composed semantics),
        // so the gate scrolls the conversation_timeline TO THE MARKER before
        // requiring the timeline-scoped count to hold == 1 on three
        // consecutive polls. Fail-closed: a genuinely lost marker keeps the
        // count at 0 through the re-scrolls and times the gate out.
        var consecutiveHolds = 0
        composeRule.waitUntil(timeoutMillis = 60_000) {
            if (timelineMarkerCount(marker) == 0) {
                runCatching {
                    composeRule.onNodeWithTag("conversation_timeline")
                        .performScrollToNode(hasText(marker))
                }
            }
            consecutiveHolds =
                if (timelineMarkerCount(marker) == 1) consecutiveHolds + 1 else 0
            consecutiveHolds >= 3
        }

        // ---- POINT D: the restored studio — the DEVICE assertions. -------
        val diagnostic = studioDiagnostic("D", marker)
        println("DIAG-D $diagnostic")
        assertEquals(
            "the reverse leg's marker must appear EXACTLY ONCE in the conversation timeline",
            1, timelineMarkerCount(marker)
        )
        assertEquals(
            "the reverse leg's durable log must hold the marker turn EXACTLY ONCE",
            1, durableTurnMarkerCount(marker)
        )
        assertEquals(
            "the post-switch navigation must NOT create a new session either",
            sessionCountWithJourney, durableSessionCount()
        )
    }
}
