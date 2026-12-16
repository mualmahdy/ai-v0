package com.example.presentation

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.application.registry.ComponentRegistry
import com.example.application.rag.KnowledgePersistenceService
import com.example.application.rag.RagPipelineService
import com.example.application.usecases.ManageMemoryUseCase
import com.example.domain.core.workspace.Workspace
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.persistence.entities.KnowledgeDocumentEntity
import com.example.presentation.ui.screens.knowledge.KnowledgeScreen
import com.example.presentation.viewmodel.KnowledgeViewModel
import com.example.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ============================================================================
 * KnowledgeRoborazziMatrixTest — the TL-09 matrix pass for the KNOWLEDGE
 * surface (know_* wave-4 surface)
 * ============================================================================
 *
 * Both language faces over the SAME honest loaded state: the REAL Room
 * persistence (the production KnowledgePersistenceService construction
 * AppContainer uses) seeded through the production DAO with two knowledge
 * documents — exactly the NavigationShellTest seeding pattern — under the
 * REAL RagPipelineService.
 *
 * Baseline-record reason (rule 18.9): first captures for this surface in
 * both faces — the screen renders through the know_* resources (wave 4),
 * so the captures pin the production per-locale rendering (the tab counts
 * through displayInt, the doc rows through displayDateTime). The seeded
 * document TITLES stay their seeded Arabic (user content per D-16).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class KnowledgeRoborazziMatrixTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var db: AppDatabase
    private lateinit var viewModel: KnowledgeViewModel
    private val activeWorkspace = MutableStateFlow<Workspace?>(null)
    private var serviceScope: CoroutineScope? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        if (this::viewModel.isInitialized) viewModel.viewModelScope.cancel()
        serviceScope?.cancel()
        if (this::db.isInitialized) db.close()
        Dispatchers.resetMain()
    }

    private suspend fun seedDoc(docId: String, title: String) {
        db.knowledgeDocumentDao().insertOrUpdate(
            KnowledgeDocumentEntity(
                id = docId,
                workspaceId = "ws_shot",
                projectId = null,
                title = title,
                sourceUri = "shot://$docId",
                content = "محتوى مستند اللقطة $docId",
                tagsJson = "[]",
                totalChunks = 3,
                totalTokensEstimated = 128,
                createdAtEpochMs = 1_700_000_000_000L,
                updatedAtEpochMs = 1_700_000_000_000L
            )
        )
    }

    private fun captureKnowledge(dir: String, direction: LayoutDirection) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also { serviceScope = it }
        kotlinx.coroutines.runBlocking {
            seedDoc("doc_shot_1", "دليل الهيكلية العامة")
            seedDoc("doc_shot_2", "ملاحظات المراجعة الأمنية")
        }
        activeWorkspace.value = Workspace(
            id = "ws_shot",
            name = "مساحة اللقطة",
            description = "",
            activeProjectId = 0L
        )
        val registry = ComponentRegistry()
        val persistence = KnowledgePersistenceService(
            documentDao = db.knowledgeDocumentDao(),
            chunkDao = db.documentChunkDao()
        )
        val pipeline = RagPipelineService(
            resourceRegistry = registry.resourceRegistry,
            runtimeAdapterResolver = registry.runtimeAdapterResolver,
            fallbackEmbeddingProvider = null,
            persistenceService = persistence,
            workspaceIdProvider = { activeWorkspace.value?.id ?: "ws_shot" }
        )
        viewModel = KnowledgeViewModel(
            ragPipelineService = pipeline,
            manageMemoryUseCase = ManageMemoryUseCase(
                FakeMemoryRepositoryForShot()
            ),
            activeWorkspace = activeWorkspace
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    KnowledgeScreen(
                        knowledgeViewModel = viewModel,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        composeTestRule.waitUntil(10_000) {
            viewModel.state.value.knowledgeDocuments.any { it.id == "doc_shot_1" }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(filePath = "$dir/knowledge_loaded.png")
    }

    @Test
    @Config(qualifiers = "ar-" + RobolectricDeviceQualifiers.Pixel8)
    fun knowledge_loaded_ar_rtl() {
        captureKnowledge("src/test/screenshots/knowledge", LayoutDirection.Rtl)
    }

    @Test
    @Config(qualifiers = "en-" + RobolectricDeviceQualifiers.Pixel8)
    fun knowledge_loaded_en_ltr() {
        captureKnowledge("src/test/screenshots/knowledge_en", LayoutDirection.Ltr)
    }
}

/** Minimal in-memory MemoryRepositoryPort (the knowledge VM's memory seam —
 *  the same port-level fake the feature suite uses; the services above it
 *  are REAL). */
private class FakeMemoryRepositoryForShot : com.example.domain.ports.memory.MemoryRepositoryPort {
    override suspend fun storeMemory(entry: com.example.domain.core.memory.MemoryEntry):
        com.example.domain.core.Outcome<Unit, com.example.domain.core.memory.VectorStoreFailure> =
        com.example.domain.core.Outcome.Success(Unit)

    override suspend fun retrieveMemories(
        query: String,
        topK: Int,
        minConfidence: Float
    ): com.example.domain.core.Outcome<
        List<com.example.domain.core.memory.ScoredMemoryRecord>,
        com.example.domain.core.memory.VectorStoreFailure
        > = com.example.domain.core.Outcome.Success(emptyList())

    override suspend fun getAllActiveMemories():
        com.example.domain.core.Outcome<List<com.example.domain.core.memory.MemoryEntry>, com.example.domain.core.memory.VectorStoreFailure> =
        com.example.domain.core.Outcome.Success(emptyList())

    override suspend fun deleteMemory(id: String):
        com.example.domain.core.Outcome<Unit, com.example.domain.core.memory.VectorStoreFailure> =
        com.example.domain.core.Outcome.Success(Unit)
}
