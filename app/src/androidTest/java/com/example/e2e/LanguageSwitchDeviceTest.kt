package com.example.e2e

import android.app.LocaleManager
import android.view.View
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.AiV0Application
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ============================================================================
 * LanguageSwitchDeviceTest — TN-13 (Phase 3 / D-16 / OD-05) on-device
 * acceptance: switching the language while standing in a DEEP screen.
 * ============================================================================
 *
 * The API 33+ OFFICIAL path, live: the CI emulator (API 34, e2e-device.yml)
 * runs the REAL framework — `LocaleManager.setApplicationLocales()`
 * persists the choice in system storage, applies it as a real configuration
 * change, recreates the activity itself, and the app's resources re-resolve
 * (Arabic from values/ · English from values-en). The JVM matrix
 * (LanguageSwitchJourneyTest @ 24–32 compat; LanguageSwitchFrameworkPathTest
 * @ 33+ store/read paths) pins the same contracts at the unit level; THIS
 * suite is the live-framework adjudication of the journey.
 *
 * ORDER-INDEPENDENCE (the CI adjudication lesson, run 282+): the framework
 * per-app store is PROCESS-GLOBAL and OUTLIVES every test method and class —
 * a test that ends in Arabic silently re-bases every later method's
 * "boots in English" premise (and any later class's). Every method therefore
 * starts from a SELF-ESTABLISHED baseline (applyPreference(SYSTEM) + a wait
 * until the CURRENT activity's effective locale is English), and the class
 * @After resets to SYSTEM so nothing leaks into the suite's later classes.
 *
 * NAMING (the repo's standing correction): JVM-valid identifiers WITHOUT
 * spaces (D8 rejects backtick names at dexBuilderDebugAndroidTest).
 */
@RunWith(AndroidJUnit4::class)
class LanguageSwitchDeviceTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** The application through the instrumentation's target context — NEVER
     *  through composeRule.activity (which is mid-recreation at the switch
     *  points and DESTROYED by test 3's reopen leg / the @After cleanup).
     *  The cast target is the target context's APPLICATION — the process's
     *  single AiV0Application (the manifest's android:name) — NEVER the
     *  ContextImpl itself: applicationContext is process-scoped and stays
     *  valid across activity destruction and mid-recreation, which is
     *  exactly what the @After reset and test 3's post-reopen resolution
     *  need. (The definitive CI cycle caught the a92b1bd rewrite casting
     *  the context directly: an unconditional ContextImpl CCE at every
     *  app() call.) */
    private fun app(): AiV0Application =
        InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as AiV0Application

    /** The deterministic per-test baseline: release any override a previous
     *  method/class may have persisted, then wait for the CURRENT activity
     *  to actually resolve English (the framework applies the empty per-app
     *  list and recreates as needed). Idempotent: a no-op when already at
     *  the system default.
     *
     *  POLL DISCIPLINE (the harness lesson of the two harness-fix rounds):
     *  the per-app write can trigger a REAL framework recreation, and the
     *  activity accessor THROWS while that window is open (the old activity
     *  already destroyed, the new one not yet created). The poll therefore
     *  (a) first waits for the write to land in the framework store (the
     *  write authority on 33+) and (b) treats a transiently-invalid
     *  activity as "not yet at the baseline" instead of letting the
     *  accessor's exception kill the wait from inside the poll loop. */
    private fun ensureEnglishBaseline() {
        runBlocking {
            app().appLanguageController.applyPreference(
                com.example.domain.core.ui.AppLanguagePreference.SYSTEM
            )
        }
        composeRule.waitUntil(timeoutMillis = 90_000) {
            val stored = app().getSystemService(LocaleManager::class.java)?.applicationLocales
            stored == null || stored.isEmpty
        }
        composeRule.waitUntil(timeoutMillis = 90_000) {
            try {
                composeRule.activity.resources.configuration.locales.get(0)?.language == "en"
            } catch (t: Throwable) {
                // Mid-recreation: the tracked activity is transiently not in
                // a queryable state — the baseline has not settled yet.
                false
            }
        }
    }

    /** The class-leak cleanup: the framework per-app store outlives the
     *  class — reset to SYSTEM so the suite's later classes inherit the
     *  honest system default. A pure controller write; NO UI interaction
     *  (the rule's activity may already be destroyed). */
    @After
    fun resetToSystemAfterTest() {
        runBlocking {
            app().appLanguageController.applyPreference(
                com.example.domain.core.ui.AppLanguagePreference.SYSTEM
            )
        }
    }

    private fun awaitShellBoot() {
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            "the app must boot past the failure gate on a clean device",
            composeRule.onAllNodesWithTag("bootstrap_failure_gate").fetchSemanticsNodes().isEmpty()
        )
    }

    /** The CURRENT activity's own string resolution — follows the live
     *  per-app locale (Arabic after an ar override; English after en). */
    private fun currentLanguageCategoryLabel(): String =
        composeRule.activity.getString(R.string.settings_cat_language)

    /**
     * PICKER-DRIVE FAILURE EVIDENCE (the AR→EN "radio_language_english not
     * found" device failure): a compact, single-line, READ-ONLY snapshot of
     * the language section as the LIVE UNMERGED semantics tree reports it —
     * the header chevron's own state description (expanded / collapsed: the
     * production `expanded` flag as the UI itself exposes it), the card /
     * title / list geometry in dp, every live-region node (the shell's
     * snackbar surface) with its bounds, the list's scroll position and the
     * composed radio-row count. It never acts on the UI; a failure here can
     * only degrade the evidence, never the journey.
     */
    private fun languageSectionSnapshot(phase: String): String = try {
        val resources = composeRule.activity.resources
        val density = resources.displayMetrics.density
        fun dp(px: Float): Int = Math.round(px / density)
        fun box(node: SemanticsNode): String {
            val b = node.boundsInRoot
            return "${dp(b.left)},${dp(b.top)}-${dp(b.right)},${dp(b.bottom)}"
        }
        val all = ArrayList<SemanticsNode>()
        fun walk(node: SemanticsNode) {
            all.add(node)
            node.children.forEach { walk(it) }
        }
        composeRule.onAllNodes(isRoot(), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .forEach { walk(it) }
        fun tagOf(node: SemanticsNode): String =
            node.config.getOrElse(SemanticsProperties.TestTag) { "" }
        fun firstText(node: SemanticsNode): String {
            val own = node.config.getOrElse(SemanticsProperties.Text) { emptyList() }
            if (own.isNotEmpty()) return own[0].text
            for (child in node.children) {
                val found = firstText(child)
                if (found.isNotEmpty()) return found
            }
            return ""
        }
        val hide = composeRule.activity.getString(R.string.set_section_hide)
        val show = composeRule.activity.getString(R.string.set_section_show)
        val card = all.firstOrNull { tagOf(it) == "settings_cat_language" }
        val cardDescriptions = ArrayList<String>()
        fun collectDescriptions(node: SemanticsNode) {
            cardDescriptions.addAll(
                node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
            )
            node.children.forEach { collectDescriptions(it) }
        }
        if (card != null) collectDescriptions(card)
        val chevron = when {
            cardDescriptions.contains(hide) -> "expanded"
            cardDescriptions.contains(show) -> "collapsed"
            else -> "unknown"
        }
        val titles = composeRule.onAllNodesWithText(
            currentLanguageCategoryLabel(),
            useUnmergedTree = true
        ).fetchSemanticsNodes()
        val snacks = all.filter { it.config.contains(SemanticsProperties.LiveRegion) }
        val snackText = snacks.joinToString(" ; ") { "${box(it)} \"${firstText(it).take(24)}\"" }
        val list = all.firstOrNull { tagOf(it) == "settings_categories_list" }
        val range = list?.let { node ->
            if (node.config.contains(SemanticsProperties.VerticalScrollAxisRange)) {
                node.config[SemanticsProperties.VerticalScrollAxisRange]
            } else {
                null
            }
        }
        val scroll = if (range != null) {
            "${Math.round(range.value())}/${Math.round(range.maxValue())}"
        } else {
            "?"
        }
        val radios = all.count { tagOf(it) in LANGUAGE_RADIO_TAGS }
        "$phase{root=${all.firstOrNull()?.let { box(it) }} fs=${resources.configuration.fontScale} " +
            "chev=$chevron card=${card?.let { box(it) }} " +
            "title#${titles.size}=${titles.firstOrNull()?.let { box(it) }} " +
            "snack#${snacks.size}=[$snackText] list=$scroll radios=$radios}"
    } catch (t: Throwable) {
        "$phase{diag-error ${t.javaClass.simpleName}: ${t.message?.take(80)}}"
    }

    /** The label a given locale renders — resolved through a CONFIGURATION-
     *  PINNED context created from the PROCESS-SCOPED application, NEVER
     *  from composeRule.activity: these labels are evaluated inside poll
     *  loops that run straight through the framework's recreation window,
     *  where the activity accessor would throw (the labelFor precedent on
     *  the JVM half of the matrix — the same app-context resolution). */
    private fun localeForcedLabel(languageTag: String): String {
        val config = android.content.res.Configuration()
        config.setLocale(java.util.Locale.forLanguageTag(languageTag))
        return app().createConfigurationContext(config).getString(R.string.settings_cat_language)
    }

    /** The durable session count for the ACTIVE workspace (the registry
     *  the studio persists through — a new session would add a row). */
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

    /**
     * THE MARKER'S OCCURRENCES INSIDE THE CONVERSATION TIMELINE ONLY — the
     * message stream is where the no-duplication contract lives.
     *
     * A WHOLE-tree text count is NOT that contract: the first-turn titling
     * policy (ConversationSessionService.titleFromPrompt — "the default
     * title becomes the prompt") legitimately renders the SAME marker as
     * the active session's TITLE in the chat header, OUTSIDE the timeline.
     * That second semantics occurrence is honest production rendering (a
     * title, not a duplicated message), and it appears asynchronously once
     * the failed execution persists its turn — the timing that made the
     * old whole-tree `== 1` assertion flip to 2 mid-journey (run 309's
     * recorded EN→AR failure). The duplication CONTRACT is measured on
     * the timeline's own subtree, and the durable truth is asserted
     * directly from the database (durableTurnMarkerCount below) — STRONGER
     * than the old whole-tree count, not weaker.
     */
    private fun timelineMarkerCount(marker: String): Int =
        composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().count { node ->
            generateSequence(node.parent) { it.parent }.any { ancestor ->
                ancestor.config.contains(
                    androidx.compose.ui.semantics.SemanticsProperties.TestTag
                ) && ancestor.config[
                    androidx.compose.ui.semantics.SemanticsProperties.TestTag
                ] == "conversation_timeline"
            }
        }

    /**
     * THE DURABLE TRUTH behind the display: the marker's turn rows across
     * the ACTIVE workspace/project's sessions. Exactly ONE row is the
     * contract (the switch must not duplicate OR lose the persisted turn);
     * two rows would be a REAL duplicated turn — the display-scoped count
     * alone could never prove this.
     */
    private fun durableTurnMarkerCount(marker: String): Int = runBlocking {
        kotlinx.coroutines.withTimeout(30_000) {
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
    }

    /**
     * THE SESSION-BOUND durable read (the mandated diagnosis discipline): the
     * marker's turn rows are counted against the ACTUAL session that carries
     * the marker's title — never a whole-DB marker sweep. Resolves that one
     * session among the ACTIVE workspace/project's sessions and returns its
     * (sessionId, matching turn rows) so the journey can prove the SAME
     * session identity held the SAME single turn before and after the switch.
     */
    private fun sessionBoundMarkerTurn(marker: String): Pair<String?, Int> = runBlocking {
        kotlinx.coroutines.withTimeout(30_000) {
            val container = app().appContainer
            val wsId = container.workspaceRuntimeService.awaitActiveWorkspaceId(timeoutMs = 90_000)
                ?: error("workspace runtime never became active")
            val ws = container.workspaceRuntimeService.activeWorkspace.value
                ?: error("active workspace mirror missing")
            val sessions = container.database.conversationSessionDao()
                .forWorkspaceAndProjectOnce(wsId, ws.activeProjectId.takeIf { it > 0L })
            val titled = sessions.filter { it.title == marker }
            val sessionId = titled.singleOrNull()?.sessionId
            val rows = sessionId?.let { id ->
                container.database.conversationTurnDao().forSessionOnce(id)
                    .count { it.prompt == marker }
            } ?: 0
            sessionId to rows
        }
    }

    /**
     * THE SETTLE GATE for the timeline-scoped contract — the ADJUDICATED
     * root of the a938a7e cycle (the settle-gate timeout): the marker's
     * user entry EXISTS in the timeline state and in the DB (the
     * four-point diagnostics prove it — boundSession/boundTurnRows == 1 at
     * A/B/C, and the marker text IS on screen through the header's TITLE
     * echo), but the count reads only COMPOSED semantics, and the user
     * entry sits ABOVE THE COMPOSED FOLD: the CI environment has no LLM,
     * so the kernel answers with the long Arabic ASK_USER message
     * ("لا يوجد مورد LLM متاح…"), the tall failed-answer entry becomes
     * the LAST item, the follow-scroll pins its BOTTOM to the viewport
     * bottom (HOTFIX R2 tall-item policy — with the IME up at the send,
     * the timeline viewport is a fraction of the 640dp screen), the user
     * entry is pushed entirely above the viewport, and the
     * rememberSaveable-restored list position preserves that fold on
     * return — DIAG-A-rev: timelineEntryIds == asst_…_1 ONLY, positions ==
     * [chat_header] only, while the FORWARD leg (same journey, same
     * Arabic answer, entry composed at sample time) counts 1 — the exact
     * fold-fragility class the repo has already fixed ONCE for the
     * Settings title (awaitRestoredSettingsIn scrolls the category back
     * into the composed region before the title check — the same
     * discipline, applied here to the timeline).
     *
     * THE GATE therefore scrolls the conversation_timeline TO THE MARKER
     * whenever the count reads 0 (self-healing: a relaunch that restores
     * an above-the-fold position simply re-scrolls), then requires the
     * timeline-scoped count to hold == 1 on THREE CONSECUTIVE POLLS
     * before the literal assertion (the await-then-assert determinism
     * family). FAIL-CLOSED, not weaker: a genuinely lost marker (not in
     * the timeline at all) keeps the count at 0 through the re-scrolls
     * (performScrollToNode finds nothing; the throw is contained) and
     * times out the gate; the exactly-once contract is still asserted
     * verbatim on the timeline's own subtree — scrolling the list to the
     * message is READING the timeline, not bypassing it.
     */
    private fun awaitTimelineMarkerOnce(marker: String) {
        var consecutiveHolds = 0
        composeRule.waitUntil(timeoutMillis = 60_000) {
            if (timelineMarkerCount(marker) == 0) {
                // THE FOLD DISCIPLINE: compose the marker's entry before
                // counting. scrollToNode reaches items beyond the composed
                // region (that is its purpose); a marker absent from the
                // timeline entirely (real loss) makes this throw — contained
                // on purpose: the gate then times out honestly.
                runCatching {
                    composeRule.onNodeWithTag("conversation_timeline")
                        .performScrollToNode(hasText(marker))
                }
            }
            consecutiveHolds =
                if (timelineMarkerCount(marker) == 1) consecutiveHolds + 1 else 0
            consecutiveHolds >= 3
        }
    }

    /**
     * THE MANDATED JOURNEY DIAGNOSTICS — a compact snapshot of the studio
     * journey's state at one point (A: after the send; B: after the durable
     * turn; C: after the switch; D: after the back to the studio). Records
     * the marker's every on-screen position with its TestTag ancestor chain,
     * the composed timeline entries' stable ids (the in-memory ViewModel's
     * own entry ids — a durable-reload rebuild would mint `u_<turnId>` ids
     * instead, so a surviving `user_message_user_<executionId>` id is the
     * ViewModel-identity evidence), the session-bound durable rows, and the
     * workspace/project scope. Printed unconditionally so the next device
     * run's logcat evidence carries the state continuity directly.
     */
    private fun journeyDiagnostics(phase: String, marker: String): String {
        val positions = composeRule.onAllNodesWithText(marker, useUnmergedTree = true)
            .fetchSemanticsNodes().map { node ->
                val chain = ArrayList<String>()
                var ancestor: SemanticsNode? = node.parent
                while (ancestor != null) {
                    if (ancestor.config.contains(SemanticsProperties.TestTag)) {
                        chain.add(ancestor.config[SemanticsProperties.TestTag].toString())
                    }
                    ancestor = ancestor.parent
                }
                "[${chain.joinToString(">")}]"
            }
        val timelineEntries = ArrayList<String>()
        composeRule.onAllNodesWithTag("conversation_timeline").fetchSemanticsNodes()
            .forEach { timelineRoot ->
                fun walk(node: SemanticsNode) {
                    if (node.config.contains(SemanticsProperties.TestTag)) {
                        val tag = node.config[SemanticsProperties.TestTag].toString()
                        if (tag.startsWith("user_message_") ||
                            tag.startsWith("assistant_message_")
                        ) {
                            timelineEntries.add(tag.substringAfter('_').substringAfter('_'))
                        }
                    }
                    node.children.forEach { walk(it) }
                }
                walk(timelineRoot)
            }
        val (sessionId, boundRows) = sessionBoundMarkerTurn(marker)
        return runBlocking {
            val container = app().appContainer
            val wsId = container.workspaceRuntimeService.awaitActiveWorkspaceId(timeoutMs = 90_000)
                ?: error("workspace runtime never became active")
            val ws = container.workspaceRuntimeService.activeWorkspace.value
                ?: error("active workspace mirror missing")
            val sessionCount = container.database.conversationSessionDao()
                .forWorkspaceAndProjectOnce(wsId, ws.activeProjectId.takeIf { it > 0L })
                .size
            "DIAG-$phase{ws=${ws.id} project=${ws.activeProjectId} " +
                "sessions=$sessionCount boundSession=...${sessionId?.takeLast(8)} " +
                "boundTurnRows=$boundRows timelineCount=${timelineMarkerCount(marker)} " +
                "positions=${positions.joinToString(" ; ")} " +
                "timelineEntryIds=${timelineEntries.distinct().joinToString(",")}}"
        }
    }

    private fun pickLanguage(radioTag: String) {
        // ----------------------------------------------------------------
        // THE MEASURED DEFECTS THIS DRIVE AVOIDS (the CI failures of runs
        // 301/302/303, reproduced and measured locally on the REAL screen
        // geometry — see LanguagePickerDriveMechanicsTest for the pins):
        //
        //  1. A CENTER click on the EXPANDED category card lands inside
        //     the picker content — ON A RADIO ROW (measured: the expanded
        //     card's center hits radio_language_system) — silently
        //     SELECTING a language instead of toggling the section.
        //  2. A CENTER click on the COLLAPSED card lands in the shell's
        //     error-snackbar band when the card sits at the viewport fold
        //     (measured: the execution-error snackbar occupies
        //     597-632dp while the card's center sits at 604dp) — the
        //     overlay consumes the click and the section NEVER opens.
        //  3. Waiting for a radio WITHOUT scrolling the list can never
        //     resolve when the radio rows are below the composed fold.
        //
        // The drive therefore reads the section state from the LIVE tree
        // (never assumes it), opens through the header's own SEMANTICS
        // ACTION (no touch point exists to be consumed — see the open
        // mechanism below), proves the open from the tree, and selects
        // the target row through ITS semantics action.
        // ----------------------------------------------------------------
        composeRule.onNodeWithTag("settings_categories_list")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("settings_cat_language")
            )

        // The explicit existence wait keeps the click off a node that is
        // still settling after the scroll (the pickLanguage robustness
        // lesson from the harness-fix sessions).
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag("settings_cat_language")
                .fetchSemanticsNodes()
                .size == 1
        }

        // Read the ACTUAL open/closed state from the live semantics tree
        // — never assume it: the section survives the framework's
        // activity recreation EXPANDED (rememberSaveable), and a fresh
        // settings entry starts COLLAPSED. Clicking the card while it is
        // already open would toggle it closed (or select a radio — see
        // defect 1) and hide the very rows this drive must click.
        val categoryAlreadyOpen = LANGUAGE_RADIO_TAGS.any { tag ->
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
        val preClick = languageSectionSnapshot("pre")
        if (!categoryAlreadyOpen) {
            // OPEN THROUGH THE HEADER'S OWN SEMANTICS ACTION — never a touch.
            //
            // WHY NOT A TOUCH (CI run 50360039057: even the unmerged-title
            // performClick left radio_language_english absent):
            // performClick is a REAL TOUCH at the node's center, and the
            // card's on-screen position is not the driver's to choose —
            // performScrollToNode brings an ALREADY-COMPOSED node into view
            // by the SMALLEST scroll (the library's scrollToNode), which
            // parks the card FLUSH AGAINST THE VIEWPORT'S BOTTOM EDGE: the
            // exact strip the shell's bottom-anchored error snackbar
            // overlays. The reverse leg arrives here right after a failed
            // execution, with the taller Arabic snackbar up. The previous
            // mitigation only moved the touch point ~10dp (586.5dp vs the
            // 597dp band top, measured on the JVM twin's 411x731dp
            // viewport); the e2e workflow pins no AVD profile, so the CI
            // viewport and the Arabic message's line count are not that
            // twin's — every touch point is an assumption about geometry
            // this driver does not control.
            //
            // A semantics OnClick is what accessibility services invoke:
            // it runs the header's REAL onToggle on the production node
            // whatever overlays or clips it. The collapsed card carries
            // exactly ONE clickable (the header) — the structural pin
            // LanguagePickerDriveMechanicsTest PIN3 holds — so the
            // selector below is exact (and fails loudly, with the
            // evidence payload, if that ever stops being true).
            //
            // The open is then PROVEN from the live tree (a language radio
            // row composed) before anything else runs — a click that
            // returned without throwing is not evidence of anything.
            try {
                composeRule.onNode(
                    hasClickAction() and hasAnyAncestor(hasTestTag("settings_cat_language"))
                ).performSemanticsAction(SemanticsActions.OnClick)
                composeRule.waitUntil(timeoutMillis = 30_000) {
                    LANGUAGE_RADIO_TAGS.any { tag ->
                        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
                    }
                }
            } catch (t: Throwable) {
                throw AssertionError(
                    "PICKER-DIAG open-failed radio=$radioTag $preClick " +
                        "${languageSectionSnapshot("fail")} cause=${t.javaClass.simpleName}",
                    t
                )
            }
        }

        // Bring the TARGET radio into the composed region through the
        // LIST's scroll-to-node (reaches rows beyond the fold; a no-op
        // scroll when the open above already composed it).
        val postClick = languageSectionSnapshot("post")
        try {
            composeRule.onNodeWithTag("settings_categories_list")
                .performScrollToNode(
                    androidx.compose.ui.test.hasTestTag(radioTag)
                )
        } catch (e: AssertionError) {
            // The failure carries its OWN evidence (the D5 precedent): the
            // section's state as the live tree reported it before the open
            // click, right after it, and at the failure.
            throw AssertionError(
                "PICKER-DIAG radio=$radioTag alreadyOpen=$categoryAlreadyOpen " +
                    "$preClick $postClick ${languageSectionSnapshot("fail")}",
                e
            )
        }
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag(radioTag)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Select through the row's own semantics action (the same reasoning
        // as the header: the row sits where the library's minimal scroll
        // leaves it, possibly under the snackbar band, and a touch center
        // is a geometry assumption — which is also why the old "scroll one
        // more category to clear the band" mitigation is gone: nothing
        // here needs the row to be touchable). The row's REAL onClick runs — the
        // policy write, the framework's per-app locale change and the
        // activity recreation that follow are exactly the production
        // path; what the test then adjudicates is that switch itself
        // (awaitRestoredSettingsIn / assertEffectiveLanguage / the
        // framework store), not hit-testing.
        composeRule.onNodeWithTag(radioTag)
            .performSemanticsAction(SemanticsActions.OnClick)
    }

    /** Waits for the restored Settings screen after a language switch:
     *  the destination restored (the framework's own recreation) AND the
     *  language-category title rendering the NEW language. The title
     *  check runs AFTER scrolling the category back into the composed
     *  region — the restored list position can sit anywhere in the list,
     *  and a text check against an arbitrary scroll position is exactly
     *  the fold-fragility the picker drive's measurement documented. */
    private fun awaitRestoredSettingsIn(languageTag: String) {
        composeRule.waitUntil(timeoutMillis = 90_000) {
            // MID-RECREATION POLL DISCIPLINE (the ensureEnglishBaseline
            // precedent, applied to this helper by the 9b524e4 cycle's
            // evidence): the per-app locale relaunch leaves a window where
            // the rule has NO compose hierarchy yet — the old activity is
            // destroyed and the new one has not composed — inside which
            // fetchSemanticsNodes THROWS instead of returning a list
            // (IllegalStateException "No compose hierarchies found in the
            // app", the 9b524e4 cycle's systemDefault leg, ~200ms behind
            // the ar-switch relaunch). The throw is "not yet restored", not
            // a failure: caught here so the poll keeps waiting; a genuinely
            // broken app still fails through the 90s timeout.
            try {
                composeRule.onAllNodesWithTag("screen_settings")
                    .fetchSemanticsNodes().isNotEmpty()
            } catch (t: Throwable) {
                // Mid-recreation: the tracked activity is transiently not in
                // a queryable state — the restored screen has not settled.
                false
            }
        }
        composeRule.onNodeWithTag("settings_categories_list")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("settings_cat_language")
            )
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithText(localeForcedLabel(languageTag))
                .fetchSemanticsNodes().isNotEmpty()
        }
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

    private fun assertEffectiveLanguage(languageTag: String) {
        val activity = composeRule.activity
        assertEquals(
            "the activity's effective locale must be $languageTag",
            languageTag,
            activity.resources.configuration.locales.get(0)?.language
        )
        val expectedDirection = if (languageTag == "ar") {
            View.LAYOUT_DIRECTION_RTL
        } else {
            View.LAYOUT_DIRECTION_LTR
        }
        assertEquals(
            "the activity's layout direction must follow the effective locale",
            expectedDirection,
            activity.resources.configuration.layoutDirection
        )
        assertEquals(
            "the window itself must be mirrored consistently",
            expectedDirection,
            activity.window.decorView.layoutDirection
        )
        assertEquals(
            "the CURRENT activity's own string resolution must render the $languageTag resource",
            localeForcedLabel(languageTag),
            currentLanguageCategoryLabel()
        )
    }

    // ------------------------------------------------------------------
    // TN-13 — the full live journey (EN boot → deep screen → switch AR)
    // ------------------------------------------------------------------

    @Test
    fun tn13_deepScreenLanguageSwitch_preservesDestinationSessionWorkspaceMessages() {
        awaitShellBoot()
        ensureEnglishBaseline()
        assertEffectiveLanguage("en")

        // ---- The real working context: a session + a durable marker turn.
        val marker = "TN13 live marker 132"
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
        // ---- POINT A: right after the send, before leaving the studio ------
        // (the optimistic ChatEntry.User is on screen; the durable row may
        // not exist yet — the marker's Compose presence proves NOTHING about
        // persistence, which is exactly why point B below waits on the DB).
        println(journeyDiagnostics("A-fwd", marker))
        val sessionCountWithJourney = durableSessionCount()
        assertEquals(
            "the Home CTA must have created exactly one new session",
            sessionCountBefore + 1, sessionCountWithJourney
        )

        // ---- POINT B: the durable turn, BOUND to the actual session, BEFORE
        // the switch — a bounded wait on the DATABASE (never a Compose-text
        // wait): exactly ONE row with prompt == marker in the ACTUAL
        // session's log. The switch is only allowed to start from a
        // durably-persisted turn; anything else is a data-loss bug the
        // journey must fail on, not paper over.
        composeRule.waitUntil(timeoutMillis = 30_000) {
            val (sessionId, rows) = sessionBoundMarkerTurn(marker)
            sessionId != null && rows == 1
        }
        val boundSessionBefore = sessionBoundMarkerTurn(marker)
        assertEquals(
            "the marker turn must be persisted EXACTLY ONCE in its own session " +
                "before the switch (bound session resolved by title)",
            1, boundSessionBefore.second
        )
        println(journeyDiagnostics("B-fwd", marker))

        // ---- From the DEEP screen to the language settings.
        openSettingsFromCurrentScreen()

        // ---- THE SWITCH: English → Arabic through the REAL picker (the
        // framework's own recreation follows — no caller-side recreate).
        pickLanguage("radio_language_arabic")

        // The framework recreates the activity and applies the per-app
        // locale: the restored Settings screen renders ARABIC.
        awaitRestoredSettingsIn("ar")
        assertEffectiveLanguage("ar")
        // The framework store is the write authority (33+).
        val stored = app().getSystemService(LocaleManager::class.java)?.applicationLocales
        assertTrue(
            "the framework per-app store must hold Arabic after the switch",
            stored != null && !stored.isEmpty && stored.get(0)?.language == "ar"
        )

        // ---- The preservation contracts.
        assertEquals(
            "the language switch must NOT create a new session",
            sessionCountWithJourney, durableSessionCount()
        )
        // Back from the restored settings returns to the SAME deep screen
        // (the studio with the session).
        androidx.test.espresso.Espresso.pressBack()
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("agent_studio_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().isNotEmpty()
        }
        // ---- POINT D: the restored studio. The a938a7e cycle's settle-gate
        // timeout adjudicated the REAL root: the marker's user entry is in
        // the timeline state (boundTurnRows == 1 at B/C prove it) but sits
        // ABOVE THE COMPOSED FOLD after the tall Arabic ASK_USER answer —
        // the gate below scrolls the timeline TO THE MARKER (the same fold
        // discipline awaitRestoredSettingsIn applies to the settings title)
        // before requiring the timeline-scoped count to hold on CONSECUTIVE
        // POLLS and the literal exactly-once assertion.
        awaitTimelineMarkerOnce(marker)
        assertEquals(
            "the marker message must appear EXACTLY ONCE in the conversation timeline " +
                "after the switch (no duplication/loss in the message stream)",
            1, timelineMarkerCount(marker)
        )
        val boundSessionAfter = sessionBoundMarkerTurn(marker)
        assertEquals(
            "the SAME durable session must still hold the marker turn EXACTLY ONCE " +
                "after the switch (session identity continuity)",
            boundSessionBefore.first, boundSessionAfter.first
        )
        assertEquals(
            "the marker turn must survive the switch EXACTLY ONCE in the SAME session",
            1, boundSessionAfter.second
        )
        println(journeyDiagnostics("D-fwd", marker))
        assertEquals(
            "the durable conversation log must hold the marker turn EXACTLY ONCE " +
                "(the switch must neither duplicate nor lose the persisted turn)",
            1, durableTurnMarkerCount(marker)
        )
        // And still exactly the journey's session set.
        assertEquals(
            "the post-switch navigation must NOT create a new session either",
            sessionCountWithJourney, durableSessionCount()
        )
    }

    // ------------------------------------------------------------------
    // TN-13 — the reverse leg (AR → EN) through the same live mechanism
    // ------------------------------------------------------------------

    @Test
    fun tn13_reverseLeg_arabicToEnglish_restoresEnglishLtrAndState() {
        awaitShellBoot()
        ensureEnglishBaseline()
        assertEffectiveLanguage("en")

        // Establish Arabic first through the REAL picker.
        openSettingsFromCurrentScreen()
        pickLanguage("radio_language_arabic")
        awaitRestoredSettingsIn("ar")
        assertEffectiveLanguage("ar")

        // The reverse leg: back to home, open a session, then switch EN.
        androidx.test.espresso.Espresso.pressBack()
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty()
        }
        val marker = "TN13 reverse marker 132"
        val sessionCountBefore = durableSessionCount()
        composeRule.onNodeWithTag("btn_home_new_session").performClick()
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("agent_studio_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("prompt_text_field").performTextInput(marker)
        composeRule.onNodeWithTag("execute_prompt_button").performClick()
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().isNotEmpty()
        }
        // ---- POINT A: right after the send, before leaving the studio ------
        // (the optimistic ChatEntry.User is on screen; the marker's Compose
        // presence proves nothing about persistence — point B waits on DB).
        println(journeyDiagnostics("A-rev", marker))
        val sessionCountWithJourney = durableSessionCount()
        assertEquals(sessionCountBefore + 1, sessionCountWithJourney)

        // ---- POINT B: the durable turn, BOUND to the actual session, BEFORE
        // the reverse switch — a bounded wait on the DATABASE (never a
        // Compose-text wait): exactly ONE row with prompt == marker in the
        // ACTUAL session's log. THIS is the precondition the run-314 failure
        // left unverified — the reverse leg switched language without ever
        // proving the turn was durably persisted; the switch is now only
        // allowed to start from a proven-persisted turn.
        composeRule.waitUntil(timeoutMillis = 30_000) {
            val (sessionId, rows) = sessionBoundMarkerTurn(marker)
            sessionId != null && rows == 1
        }
        val boundSessionBefore = sessionBoundMarkerTurn(marker)
        assertEquals(
            "the reverse leg's marker turn must be persisted EXACTLY ONCE in its " +
                "own session before the switch (bound session resolved by title)",
            1, boundSessionBefore.second
        )
        println(journeyDiagnostics("B-rev", marker))

        openSettingsFromCurrentScreen()
        pickLanguage("radio_language_english")
        awaitRestoredSettingsIn("en")
        assertEffectiveLanguage("en")

        // ---- POINT C: the restored English settings — the durable scope
        // (workspace/project/session/turn row) measured across the switch.
        assertEquals(sessionCountWithJourney, durableSessionCount())
        val boundSessionAcross = sessionBoundMarkerTurn(marker)
        assertEquals(
            "the reverse switch must not lose or duplicate the persisted turn " +
                "(same session identity across the switch)",
            boundSessionBefore.first, boundSessionAcross.first
        )
        assertEquals(
            "the reverse switch must keep the marker turn EXACTLY ONCE",
            1, boundSessionAcross.second
        )
        println(journeyDiagnostics("C-rev", marker))

        // The SAME conversation preservation contracts (the reverse leg's
        // set): the timeline-scoped marker count + the durable turn row —
        // the same display/durable split as the forward leg.
        assertEquals(sessionCountWithJourney, durableSessionCount())
        androidx.test.espresso.Espresso.pressBack()
        composeRule.waitUntil(timeoutMillis = 90_000) {
            composeRule.onAllNodesWithTag("agent_studio_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithText(marker).fetchSemanticsNodes().isNotEmpty()
        }
        // ---- POINT D: the restored studio. The a938a7e cycle's settle-gate
        // timeout adjudicated the REAL root: the marker's user entry is in
        // the timeline state (boundTurnRows == 1 at B/C prove it) but sits
        // ABOVE THE COMPOSED FOLD after the tall Arabic ASK_USER answer —
        // DIAG-A-rev showed only the assistant entry composed. The gate
        // below scrolls the timeline TO THE MARKER (the same fold discipline
        // awaitRestoredSettingsIn applies to the settings title) before
        // requiring the timeline-scoped count to hold on CONSECUTIVE POLLS
        // and the literal exactly-once assertion.
        awaitTimelineMarkerOnce(marker)
        assertEquals(
            "the reverse leg's marker must appear EXACTLY ONCE in the conversation timeline",
            1, timelineMarkerCount(marker)
        )
        val boundSessionAfter = sessionBoundMarkerTurn(marker)
        assertEquals(
            "the reverse leg's SAME durable session must still hold the marker turn " +
                "EXACTLY ONCE after the switch (session identity continuity)",
            boundSessionBefore.first, boundSessionAfter.first
        )
        assertEquals(
            "the reverse leg's durable log must hold the marker turn EXACTLY ONCE",
            1, boundSessionAfter.second
        )
        println(journeyDiagnostics("D-rev", marker))
        assertEquals(
            "the reverse leg's durable log (whole-workspace sweep) must hold the " +
                "marker turn EXACTLY ONCE",
            1, durableTurnMarkerCount(marker)
        )
    }

    // ------------------------------------------------------------------
    // TN-13 — SYSTEM DEFAULT + the persisted choice across a reopen
    // ------------------------------------------------------------------

    @Test
    fun tn13_systemDefault_andReopenKeepsPersistedChoice() {
        awaitShellBoot()
        ensureEnglishBaseline()
        assertEffectiveLanguage("en")

        // (a) A manual Arabic override, then SYSTEM — the device locale
        // (en-US) must win again through the picker's system row.
        openSettingsFromCurrentScreen()
        pickLanguage("radio_language_arabic")
        awaitRestoredSettingsIn("ar")
        pickLanguage("radio_language_system")
        awaitRestoredSettingsIn("en")
        assertEffectiveLanguage("en")
        val stored = app().getSystemService(LocaleManager::class.java)?.applicationLocales
        assertTrue(
            "SYSTEM must EMPTY the framework per-app store",
            stored == null || stored.isEmpty
        )

        // (b) REOPEN AFTER THE SWITCH: switch to Arabic, finish the
        // activity, and relaunch a fresh one — the OS-persisted per-app
        // locale must drive the fresh launch (Arabic + RTL). NOTE: after
        // the finish there is NO composeRule interaction (the rule's
        // activity is destroyed — its semantics tree is gone); the reopen
        // is adjudicated purely through the relaunched scenario.
        pickLanguage("radio_language_arabic")
        awaitRestoredSettingsIn("ar")
        val scenario = composeRule.activityRule.scenario
        scenario.onActivity { it.finish() }
        // Relaunch the launcher activity (the same task).
        val intent = android.content.Intent(
            InstrumentationRegistry.getInstrumentation().targetContext,
            MainActivity::class.java
        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        val relaunched = androidx.test.core.app.ActivityScenario.launch<MainActivity>(intent)
        try {
            relaunched.onActivity { fresh ->
                assertEquals(
                    "a reopened activity must resolve the OS-persisted ARABIC per-app locale",
                    "ar",
                    fresh.resources.configuration.locales.get(0)?.language
                )
                assertEquals(
                    "the reopened activity must be RTL",
                    View.LAYOUT_DIRECTION_RTL,
                    fresh.resources.configuration.layoutDirection
                )
            }
        } finally {
            relaunched.close()
        }
    }

    private companion object {
        /** The language picker's three option rows — ANY of them composed
         *  proves the language section is open (the section's content is
         *  either fully composed through the AnimatedVisibility or not
         *  composed at all). */
        val LANGUAGE_RADIO_TAGS = listOf(
            "radio_language_system",
            "radio_language_arabic",
            "radio_language_english"
        )
    }
}
