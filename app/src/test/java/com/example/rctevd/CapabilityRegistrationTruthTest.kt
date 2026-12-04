package com.example.rctevd

import com.example.application.registry.ComponentRegistry
import com.example.domain.core.Outcome
import com.example.domain.core.capability.CapabilityType
import com.example.domain.core.tools.ToolDeclaration
import com.example.domain.core.tools.ToolFailure
import com.example.domain.core.tools.ToolInput
import com.example.domain.core.tools.ToolOutput
import com.example.domain.ports.tools.ToolPort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * ============================================================================
 * RCTEVD المرحلة الأولى (§4.1) — تسجيل حقيقة القدرات
 * ============================================================================
 *
 * `ComponentRegistry.registerTool` must propagate the tool's DECLARED
 * capabilities (`tool.declaration.providedCapabilities`) into the
 * authoritative ResourceRecord — previously a fixed `setOf(TOOL_EXECUTION)`
 * meant a file-reading tool never contributed to FILE_READ and the radar
 * derived PARTIAL forever despite a working tool (the execution map's G1).
 */
class CapabilityRegistrationTruthTest {

    private lateinit var registry: ComponentRegistry

    @Before
    fun setup() {
        registry = ComponentRegistry()
    }

    private fun tool(
        name: String,
        capabilities: Set<CapabilityType>
    ): ToolPort = object : ToolPort {
        override val declaration: ToolDeclaration = ToolDeclaration(
            name = name,
            description = "test tool",
            providedCapabilities = capabilities
        )

        override suspend fun execute(input: ToolInput): Outcome<ToolOutput, ToolFailure> =
            Outcome.Success(ToolOutput("ok"))
    }

    @Test
    fun `registerTool propagates the declared capabilities to the resource record`() {
        registry.registerTool(
            tool("read_file", setOf(CapabilityType.FILE_READ))
        )

        val record = registry.resourceRegistry.listResources()
            .first { it.resourceId.value == "read_file" }

        assertTrue(
            "the declared FILE_READ capability must reach the resource record",
            record.capabilities.contains(CapabilityType.FILE_READ)
        )
        assertTrue(
            "an in-process registered tool is genuinely executable — TOOL_EXECUTION is retained",
            record.capabilities.contains(CapabilityType.TOOL_EXECUTION)
        )
        assertFalse(
            "a read tool must NOT be attributed capabilities it does not declare",
            record.capabilities.contains(CapabilityType.CODE_ENGINEERING)
        )
    }

    @Test
    fun `registerTool does not inflate a generic tool into code engineering`() {
        registry.registerTool(
            tool("plain_tool", setOf(CapabilityType.TOOL_EXECUTION))
        )

        val record = registry.resourceRegistry.listResources()
            .first { it.resourceId.value == "plain_tool" }

        assertEquals(
            "a tool that declares only TOOL_EXECUTION stays exactly that",
            setOf(CapabilityType.TOOL_EXECUTION),
            record.capabilities
        )
    }

    @Test
    fun `a build-test tool's declared capabilities reach the record for honest gating`() {
        registry.registerTool(
            tool("run_tests", setOf(CapabilityType.TEST_EXECUTION))
        )

        val record = registry.resourceRegistry.listResources()
            .first { it.resourceId.value == "run_tests" }

        assertTrue(record.capabilities.contains(CapabilityType.TEST_EXECUTION))
        assertTrue(record.capabilities.contains(CapabilityType.TOOL_EXECUTION))
        assertFalse(record.capabilities.contains(CapabilityType.BUILD_EXECUTION))
    }

    @Test
    fun `unregisterTool removes the record from the authoritative registry`() {
        registry.registerTool(
            tool("read_file", setOf(CapabilityType.FILE_READ))
        )
        registry.unregisterTool("read_file")

        assertTrue(
            "unregistration must leave no stale record",
            registry.resourceRegistry.listResources().none { it.resourceId.value == "read_file" }
        )
    }
}
