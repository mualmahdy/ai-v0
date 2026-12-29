package com.example.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.os.Process
import com.example.AiV0Application
import com.example.application.bootstrap.BootstrapPhase
import com.example.domain.core.context.ResourceScope
import com.example.domain.core.session.ChatMode
import com.example.domain.core.session.ConversationSessionId
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ============================================================================
 * PHASE 5 (Contract V1.2 §14.3 — Gate G3) — the REAL Process Death E2E pair
 * ============================================================================
 *
 * TD-P4-02 ("no test kills the actual process on a device and proves
 * restoration after it") is closed by THIS pair plus the EXTERNAL
 * orchestrator in `.github/workflows/e2e-device.yml`:
 *
 *   1. host: cold-start the app on the real launcher path;
 *   2. host: `am instrument -e class ...#seedDurableState` — seeds the
 *      durable five (Workspace / Project / Session / Turns / Artifact)
 *      through the REAL app container (AiV0Application.appContainer —
 *      the production composition, not an isolated test database);
 *   3. host: `pidof` → OLD_PID, then `am force-stop` (the application
 *      process is terminated EXTERNALLY — the orchestrator is the CI
 *      runner host and stays alive after the kill), then `pidof` again
 *      proving the old PID is gone;
 *   4. host: explicit relaunch (`am start -W`) → NEW_PID, asserted
 *      different from OLD_PID;
 *   5. host: `am instrument -e class ...#verifyStateAfterProcessDeath
 *      -e oldPid … -e newPid …` — this class verifies everything below.
 *
 * The orchestrator (the runner host) is OUTSIDE the terminated process —
 * Activity recreation, in-process Room reopen or navigation recreation
 * cannot masquerade as Process Death here: the verify phase asserts
 * `Process.myPid() != oldPid` (it never runs inside the terminated
 * process) on top of the host's proven pidof chain, and RECORDS the
 * relation of myPid to the host-measured relaunch PID
 * (pidRelation=ATTACHED/RESTARTED — an AMS behavior; recorded evidence,
 * never an assumption).
 *
 * This file holds NO kill/relaunch logic on purpose — the kill belongs to
 * the host. The two methods are invoked in separate `am instrument` runs
 * by the workflow; running them inside one process proves nothing and is
 * not how the gate is executed.
 */
@RunWith(AndroidJUnit4::class)
class ProcessDeathE2ETest {

    companion object {
        /** The seed marker persisted in the app's files dir (survives force-stop). */
        private const val MARKER_FILE = "e2e_process_death_seed.json"

        /** Deterministic seed content (Arabic + English + digits, ~2KB). */
        private val SEED_CONTENT: ByteArray = buildString {
            append("# مخرج اختبار موت العملية — Process Death E2E artifact\n\n")
            append("Seed run: fixed deterministic bytes for SHA-256 verification.\n\n")
            for (i in 1..24) {
                append("السطر رقم $i — deterministic line $i of the seeded artifact content.\n")
            }
            append("\nEND-OF-SEED.")
        }.toByteArray(Charsets.UTF_8)

        private fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }

        private val SEED_CONTENT_SHA256: String by lazy { sha256(SEED_CONTENT) }

        private const val TURN_COUNT = 3
    }

    /** The REAL production composition (the same instance the booted app uses). */
    private fun container(): com.example.presentation.di.AppContainer {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
        return (app as AiV0Application).appContainer
    }

    private fun markerFile(): File =
        File(InstrumentationRegistry.getInstrumentation().targetContext.applicationContext.filesDir, MARKER_FILE)

    /** Awaits the REAL bootstrap state machine's READY phase (a StateFlow settle — not a sleep). */
    private suspend fun awaitBootstrapReady(timeoutMs: Long = 90_000L): BootstrapPhase.Ready {
        val state = withTimeout(timeoutMs) {
            container().workspaceRuntimeService.bootstrapState.first { it.phase is BootstrapPhase.Ready }
        }
        return state.phase as BootstrapPhase.Ready
    }

    /**
     * Awaits the service's OWN active-workspace landing (a StateFlow settle —
     * not a sleep). `bootstrapState == Ready` and `activeWorkspace != null`
     * are TWO SEPARATE landings: `WorkspaceRuntimeService.init` runs
     * `bootstrapOrchestrator.bootstrap()` — which publishes READY at its last
     * statement — and only THEN `refreshAllWorkspaces()` and
     * `refreshActiveWorkspace()` (the Room read that populates
     * `activeWorkspace`). Reading the flow right after READY therefore races
     * that read; the first orchestrated run (52413407159) lost exactly this
     * race ("active workspace must exist after relaunch") while the bootstrap
     * itself had already landed on the seeded workspace/project. The UI never
     * one-shot-reads this flow (it collects it); the verify phase now awaits
     * the ACTUAL prerequisite of its assertion instead of an adjacent signal.
     * Every original assertion after this point is unchanged — if the mirror
     * never lands, the bounded wait fails loudly (an application defect would
     * surface here, never as a silent pass).
     */
    private suspend fun awaitActiveWorkspaceLanded(timeoutMs: Long = 90_000L) {
        val landed = withTimeoutOrNull(timeoutMs) {
            container().workspaceRuntimeService.activeWorkspace.first { ws -> ws != null }
        }
        checkNotNull(landed) {
            "activeWorkspace did not land within ${timeoutMs}ms after bootstrap READY — " +
                "the runtime mirror never populated after the process death"
        }
    }

    /**
     * PHASE 1 (host-invoked): seeds the durable five through the real
     * services and asserts the write round-trips IN-PROCESS before any
     * death happens (an honest seed — nothing is claimed later that was
     * not proven here first).
     *
     * ORCHESTRATOR-ONLY PROBE: this method exists to arm the verify phase's
     * process-death scenario; only the EXTERNAL orchestrator
     * (.github/workflows/e2e-device.yml) can drive the kill/relaunch between
     * the two phases. In the plain connected suite it therefore SKIPS with
     * this documented reason (an honest NOT-RUN — never a silent pass, never
     * a fake red); the REAL gate evidence is the orchestrated run's PID +
     * bootstrap + SHA-256 assertions in the workflow's public summary.
     */
    @Test
    fun seedDurableState() = runBlocking {
        org.junit.Assume.assumeTrue(
            "ProcessDeathE2ETest#seedDurableState runs only under the external process-death orchestrator (e2e-device.yml passes -e pdOrchestrated 1)",
            InstrumentationRegistry.getArguments().getString("pdOrchestrated")?.trim() == "1"
        )
        val ready = awaitBootstrapReady()
        assertNotNull("Seed phase requires a bootstrapped app", ready)

        val app = container()
        val workspace = app.workspaceRuntimeService.createWorkspace(
            name = "مساحة موت العملية PD",
            description = "Process-death E2E seed workspace (Phase 5 §14.3)"
        )
        val project = requireNotNull(
            app.projectRuntimeService.createProject(
                workspaceId = workspace.id,
                name = "مشروع موت العملية PD",
                description = "Process-death E2E seed project",
                activate = true
            )
        ) { "seed project creation failed" }
        val session = app.conversationSessionService.createSession(
            mode = ChatMode.QUICK_CHAT,
            title = "جلسة موت العملية PD",
            projectId = project.id,
            workspaceId = workspace.id
        )
        for (i in 1..TURN_COUNT) {
            val appended = app.conversationSessionService.appendTurn(
                sessionId = session.id,
                prompt = "سؤال الاستعارة رقم $i — PD seed prompt $i",
                answer = "إجابة الاستعارة رقم $i — PD seed answer $i (ثابتة للتحقق بعد موت العملية)",
                agentName = "المحادثة السريعة",
                agentRole = "مساعد عام",
                modelResourceId = null,
                tokensConsumed = 10 + i,
                durationMs = 20L + i,
                isSuccessful = true,
                eventCount = 1,
                workspaceId = workspace.id
            )
            assertNotNull("turn $i must be appended", appended)
        }
        val artifact = app.artifactService.saveAssistantResultAsArtifact(
            workspaceId = workspace.id,
            projectId = project.id,
            sessionId = session.id.value,
            executionId = "pd_exec_seed",
            name = "مخرج موت العملية PD",
            content = SEED_CONTENT,
            mimeType = "text/markdown",
            createdBy = "process_death_e2e"
        )

        // In-process round-trip BEFORE any death: the seed itself is proven.
        val loaded = app.conversationSessionService.getSessionWithTurns(
            ConversationSessionId(session.id.value),
            workspaceId = workspace.id,
            expectedProjectId = project.id
        )
        assertNotNull("seeded session must load in-process", loaded)
        assertEquals(TURN_COUNT.toLong(), loaded!!.turns.size.toLong())
        val readBackNullable = app.artifactService.readContent(
            ResourceScope.Project(workspace.id, project.id),
            artifact.id
        )
        assertNotNull("seeded artifact content must read in-process", readBackNullable)
        val readBack = readBackNullable ?: error("unreachable — assertNotNull above")
        assertArrayEquals(SEED_CONTENT, readBack)
        assertEquals(SEED_CONTENT_SHA256, sha256(readBack))

        // The marker that the verify phase reads after the process dies.
        val marker = JSONObject()
            .put("workspaceId", workspace.id)
            .put("workspaceName", workspace.name)
            .put("projectId", project.id)
            .put("projectName", project.name)
            .put("sessionId", session.id.value)
            .put("sessionTitle", session.title)
            .put("artifactId", artifact.id)
            .put("artifactName", artifact.name)
            .put("contentSha256", SEED_CONTENT_SHA256)
            .put("turnCount", TURN_COUNT)
            .put("seededAtEpochMs", System.currentTimeMillis())
        markerFile().writeText(marker.toString(), Charsets.UTF_8)

        // Explicit instrumentation-visible evidence line for the run log.
        println(
            "PD-SEED workspace=${workspace.id} project=${project.id} session=${session.id.value} " +
                "artifact=${artifact.id} sha256=$SEED_CONTENT_SHA256 pid=${Process.myPid()}"
        )
    }

    /**
     * PHASE 2 (host-invoked with -e oldPid / -e newPid): proves this
     * verification process is a NEW process identity (never the terminated
     * one) and that every seeded entity was restored through the real
     * runtime — bootstrap READY on the original workspace, project binding,
     * session identity, ALL turns, artifact bytes and SHA-256. The
     * assertions are the contract's §14.3 list.
     */
    @Test
    fun verifyStateAfterProcessDeath() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val oldPidArg = args.getString("oldPid")?.trim()
        val newPidArg = args.getString("newPid")?.trim()
        // PLAIN-SUITE GUARD (documented skip — never a silent pass, never a
        // fake red): without the orchestrator's host-measured PIDs this
        // method cannot prove process death at all, and running it right
        // after the seed inside the SAME process would assert the OPPOSITE
        // of the gate's claim. It executes only under the external
        // orchestrator; the real evidence is the orchestrated run's PID +
        // bootstrap + SHA-256 assertions in the workflow's public summary.
        org.junit.Assume.assumeTrue(
            "verifyStateAfterProcessDeath executes only under the external process-death orchestrator (-e oldPid/-e newPid — see e2e-device.yml)",
            oldPidArg != null && newPidArg != null
        )
        val oldPid = oldPidArg?.toIntOrNull()
            ?: error("verify phase received a non-numeric oldPid ($oldPidArg)")
        val newPid = newPidArg?.toIntOrNull()
            ?: error("verify phase received a non-numeric newPid ($newPidArg)")
        val myPid = Process.myPid()

        // §14.3 process-identity pins. The host has ALREADY proven (pidof,
        // recorded in the workflow's public evidence): OLD_PID was a live
        // cold-started process on the real launcher path, died under the
        // EXTERNAL am force-stop, stayed gone, and the explicit relaunch
        // produced a different live PID (newPid). The in-process legs:
        assertTrue("old PID must be positive (got $oldPid)", oldPid > 0)
        assertTrue("new PID must be positive (got $newPid)", newPid > 0)
        assertTrue(
            "host-measured relaunch identity must differ from the terminated one (old=$oldPid new=$newPid)",
            oldPid != newPid
        )
        // The contract's own identity requirement: this instrumentation must
        // NEVER run inside the terminated process.
        assertTrue(
            "this instrumentation must not run inside the terminated process (old=$oldPid myPid=$myPid)",
            oldPid != myPid
        )
        // The relation between myPid and the host-measured relaunch PID is
        // AMS-determined and is RECORDED, never assumed: am instrument may
        // ATTACH to the already-running relaunched process (myPid == newPid)
        // or REPLACE that process with an instrumented one before this
        // method runs (myPid == a third identity). In the RESTARTED case
        // every restoration assertion below still executes strictly after
        // the externally-proven death of oldPid — inside a process that
        // started after that death and reads persisted state; the
        // kill/relaunch chain itself remains the host's recorded pidof
        // evidence. If the first orchestrated run proves ATTACHED, the
        // stronger equality pin can be restored evidence-in-hand
        // (documented follow-up).
        val pidRelation = if (myPid.toLong() == newPid.toLong()) "ATTACHED" else "RESTARTED"

        val marker = JSONObject(markerFile().readText(Charsets.UTF_8))
        val workspaceId = marker.getString("workspaceId")
        val projectId = marker.getLong("projectId")
        val sessionId = marker.getString("sessionId")
        val artifactId = marker.getString("artifactId")
        val contentSha256 = marker.getString("contentSha256")

        // 1. Bootstrap reached READY after the cold relaunch…
        val ready = awaitBootstrapReady()
        // …on the ORIGINAL workspace identity and project binding.
        assertEquals(
            "the relaunched bootstrap must land on the seeded workspace",
            workspaceId,
            ready.workspaceId
        )
        assertEquals(
            "the relaunched bootstrap must resolve the seeded project binding",
            projectId,
            ready.projectId
        )

        val app = container()

        // The service's own mirror lands AFTER the orchestrator's READY (see
        // awaitActiveWorkspaceLanded) — settle it before the one-shot read.
        awaitActiveWorkspaceLanded()
        // 2. Workspace identity through the live runtime mirror.
        val activeWorkspace = app.workspaceRuntimeService.activeWorkspace.value
        assertNotNull("active workspace must exist after relaunch", activeWorkspace)
        assertEquals(workspaceId, activeWorkspace!!.id)
        assertEquals(marker.getString("workspaceName"), activeWorkspace.name)

        // 3. Project binding + lifecycle through the real project runtime.
        val project = app.projectRuntimeService.getProject(workspaceId, projectId)
        assertNotNull("the seeded project must survive the process death", project)
        assertEquals(marker.getString("projectName"), project!!.name)
        assertEquals(
            com.example.domain.core.project.ProjectLifecycleState.ACTIVE,
            project.lifecycleState
        )

        // 4/5. Session identity + COMPLETE restoration of every turn (content, not count).
        val loaded = app.conversationSessionService.getSessionWithTurns(
            ConversationSessionId(sessionId),
            workspaceId = workspaceId,
            expectedProjectId = projectId
        )
        assertNotNull("the seeded session must survive the process death", loaded)
        assertEquals(marker.getString("sessionTitle"), loaded!!.session.title)
        assertEquals(marker.getInt("turnCount").toLong(), loaded.turns.size.toLong())
        loaded.turns.sortedBy { it.createdAtEpochMs }.forEachIndexed { index, turn ->
            val i = index + 1
            assertEquals("سؤال الاستعارة رقم $i — PD seed prompt $i", turn.prompt)
            assertEquals(
                "إجابة الاستعارة رقم $i — PD seed answer $i (ثابتة للتحقق بعد موت العملية)",
                turn.answer
            )
        }

        // 6/7. Artifact bytes + SHA-256 integrity through the scope-authorized path.
        val bytesNullable = app.artifactService.readContent(
            ResourceScope.Project(workspaceId, projectId),
            artifactId
        )
        assertNotNull("the seeded artifact's body must survive the process death", bytesNullable)
        val bytes = bytesNullable ?: error("unreachable — assertNotNull above")
        assertArrayEquals(SEED_CONTENT, bytes)
        assertEquals(contentSha256, sha256(bytes))
        val descriptor = app.artifactService.descriptor(
            ResourceScope.Project(workspaceId, projectId),
            artifactId
        )
        assertNotNull("the seeded artifact descriptor must load after relaunch", descriptor)
        assertEquals(contentSha256, descriptor!!.contentHash)

        // Explicit instrumentation-visible evidence line for the run log.
        println(
            "PD-VERIFY oldPid=$oldPid newPid=$newPid myPid=$myPid pidRelation=$pidRelation " +
                "workspace=$workspaceId project=$projectId session=$sessionId turns=${loaded.turns.size} " +
                "artifact=$artifactId sha256=$contentSha256 bootstrapReady=${ready.workspaceId}/${ready.projectId}"
        )
    }
}
