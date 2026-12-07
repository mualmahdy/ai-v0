package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  // STEP 1 stabilization (Workstream B): the container created by the test
  // below is torn down deterministically (owned scope cancelled + JOINed,
  // then the JVM-singleton DB closed and reset) — previously it leaked its
  // scopes and DB into the rest of the test JVM.
  private var testContainer: com.example.presentation.di.AppContainer? = null

  @After
  fun tearDown() {
    testContainer?.let { container ->
      runCatching {
        val scopeJob = container.applicationScope.coroutineContext[Job]
        container.applicationScope.cancel()
        if (scopeJob != null) {
          runBlocking { withTimeout(30_000) { scopeJob.join() } }
        }
      }
      runCatching { container.database.close() }
      runCatching {
        com.example.infrastructure.persistence.AppDatabase.resetInstanceForProcessDeath()
      }
    }
  }

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("AI-V0 Ultimate", appName)
  }

  @Test
  fun `test AppContainer and MainViewModel initialization`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val container = com.example.presentation.di.AppContainer(context)
    testContainer = container
    val factory = com.example.presentation.di.MainViewModelFactory(container)
    val viewModel = factory.create(com.example.presentation.viewmodel.MainViewModel::class.java)

    // (ADR-6 slice 7) MainViewModel is the honest APP SHELL now: the agent
    // catalog lives in AgentsViewModel (its owner). The shell's bootstrap
    // gate state is what this construction honestly carries.
    org.junit.Assert.assertNotNull(viewModel.uiState.value.bootstrapPhase)
    org.junit.Assert.assertNull(viewModel.uiState.value.bootstrapFailureMessage)
    // The feature factories construct over the same real container.
    val agentsFactory = com.example.presentation.di.AgentsViewModelFactory(container)
    val agentsViewModel = agentsFactory.create(com.example.presentation.viewmodel.AgentsViewModel::class.java)
    org.junit.Assert.assertNotNull(agentsViewModel.state.value.activeAgent)
    org.junit.Assert.assertTrue(agentsViewModel.state.value.availableAgents.isNotEmpty())
  }
}
