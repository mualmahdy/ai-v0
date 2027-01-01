package com.example.application.extension

import com.example.application.registry.ComponentRegistry
import com.example.domain.core.Outcome
import com.example.domain.core.capability.CapabilityType
import com.example.domain.core.extension.IntegrationDescriptor
import com.example.domain.core.extension.McpDiscoveredResource
import com.example.domain.core.extension.McpDiscoveredTool
import com.example.domain.core.extension.McpServerDescriptor
import com.example.domain.core.extension.McpTransportType
import com.example.domain.core.extension.PluginManifest
import com.example.domain.core.extension.PluginState
import com.example.domain.core.extension.SkillManifest
import com.example.domain.core.extension.SkillParameterDefinition
import com.example.domain.core.extension.SkillState
import com.example.domain.core.provider.HealthStatus
import com.example.domain.core.rethrowIfCancellation
import com.example.domain.core.tools.ToolDeclaration
import com.example.domain.core.tools.ToolFailure
import com.example.domain.core.tools.ToolInput
import com.example.domain.core.tools.ToolOutput
import com.example.domain.ports.tools.ToolPort
import com.example.infrastructure.integration.IntegrationGateway
import com.example.infrastructure.mcp.McpClient
import com.example.infrastructure.persistence.dao.ExtensionConfigDao
import com.example.infrastructure.persistence.entities.ExtensionConfigEntity
import com.example.infrastructure.skills.ExecutableSkill
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Unified Extension Manager governing Skills, Plugins, MCP Servers, and Integrations.
 * Backed by genuine MCP protocol execution, live integration authentication, and Room persistence.
 */
class ExtensionManager(
    private val componentRegistry: ComponentRegistry,
    private val mcpClient: McpClient = McpClient(),
    private val credentialStore: com.example.domain.ports.provider.SecureCredentialStoragePort? = null,
    /**
     * P1-15 FIX (audit 2026 §28): the integration gateway is now ALWAYS
     * injected by the composition root as an EGRESS-CONTROLLED instance —
     * no default self-construction outside the workspace network-policy
     * authority. (No production or test call site relies on the removed
     * default.)
     */
    private val integrationGateway: IntegrationGateway,
    private val extensionConfigDao: ExtensionConfigDao? = null,
    private val executableSkills: List<ExecutableSkill> = emptyList(),
    /**
     * CLOSURE FINAL STAGE (§5/item 3 — A4): SUPERVISED default scope — a
     * plain Job() root is poisoned permanently by one child failure,
     * cancelling every later launch ("ExtensionManager" owns long-lived
     * persistence work whose failure must stay isolated).
     */
    private val coroutineScope: CoroutineScope =
        CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
) {
    private val _skills = MutableStateFlow<List<SkillManifest>>(emptyList())
    val skills: StateFlow<List<SkillManifest>> = _skills.asStateFlow()

    private val _plugins = MutableStateFlow<List<PluginManifest>>(emptyList())
    val plugins: StateFlow<List<PluginManifest>> = _plugins.asStateFlow()

    private val registeredMcpTools = java.util.concurrent.CopyOnWriteArraySet<String>()

    private val _mcpServers = MutableStateFlow<List<McpServerDescriptor>>(emptyList())
    val mcpServers: StateFlow<List<McpServerDescriptor>> = _mcpServers.asStateFlow()

    private val _integrations = MutableStateFlow<List<IntegrationDescriptor>>(emptyList())
    val integrations: StateFlow<List<IntegrationDescriptor>> = _integrations.asStateFlow()

    init {
        bootstrapDefaultExtensions()
        loadPersistedConfigs()
    }

    private fun bootstrapDefaultExtensions() {
        // 1. Skills
        _skills.value = listOf(
            SkillManifest(
                id = "skill_clean_arch_scaffold",
                name = "هيكلة معمارية النظم النظيفة (Clean Architecture Scaffolder)",
                version = "1.2.0",
                description = "توليد ملفات ومخططات النظم المعمارية المقسمة وفق Clean Architecture وPorts/Adapters.",
                category = "ARCHITECTURE",
                requiredCapabilities = setOf(CapabilityType.LLM_GENERATION, CapabilityType.FILE_STORAGE),
                requiredTools = listOf("workspace_fs"),
                // GAP-19 (ADR-6 step 6): parameters DECLARED on the manifest —
                // the run-skill form derives from these (previously the dialog
                // branched on skillId.contains("scaffold")).
                parameters = listOf(
                    SkillParameterDefinition(
                        name = "moduleName",
                        label = "اسم الوحدة النمطية",
                        description = "سيولّد هيكل Clean Architecture كامل (domain/application/ports/infrastructure) داخل ملعب مساحة العمل.",
                        isRequired = true,
                        defaultValue = "feature_module"
                    )
                ),
                state = SkillState.ENABLED,
                isVerified = true,
                installedTimestampMs = System.currentTimeMillis()
            ),
            SkillManifest(
                id = "skill_code_review_security",
                name = "التدقيق الأمني البرمجي (Security & Policy Auditor)",
                version = "2.0.1",
                description = "فحص الشيفرات ضد تسريب المفاتيح، الثغرات الأمنية، وهجمات حقن الأوامر.",
                category = "SECURITY",
                requiredCapabilities = setOf(CapabilityType.LLM_GENERATION, CapabilityType.TOOL_EXECUTION),
                requiredTools = listOf("safe_diagnostics"),
                parameters = listOf(
                    SkillParameterDefinition(
                        name = "content",
                        label = "الشيفرة/النص المراد تدقيقه",
                        description = "فحص أمني: تسريب مفاتيح، ثغرات، حقن أوامر.",
                        isRequired = true,
                        isMultiline = true
                    )
                ),
                state = SkillState.ENABLED,
                isVerified = true,
                installedTimestampMs = System.currentTimeMillis()
            )
            // FIX F-11: `skill_automated_testing` was a manifest with NO backing
            // executable skill (executing it always failed "غير مسجلة") — removed.
        )

        // 2. Plugins — FIX F-11 (audit c03919d): the two fabricated plugin
        // manifests (git tools and a chart generator that NEVER existed as
        // executable code) are REMOVED. A plugin manifest whose declaredTools
        // have no real implementation is a UI illusion, not an extension.
        _plugins.value = emptyList()

        // 3. MCP Servers — FIX F-11 (audit c03919d): descriptors describe
        // *potential* servers. Their declared tools are NOT registered into the
        // runtime registry until a REAL discovery/handshake succeeds
        // (see registerMcpToolsInRegistry: HEALTHY-only gate).
        _mcpServers.value = listOf(
            McpServerDescriptor(
                id = "mcp_local_bridge",
                name = "Local Standard MCP Bridge",
                endpointUri = "inprocess://local-bridge",
                transportType = McpTransportType.STDIO,
                health = HealthStatus.HEALTHY,
                isEnabled = true,
                exposedTools = listOf(
                    McpDiscoveredTool("workspace_summary", "استعراض ملخص ملفات مساحة العمل الحالية", "{\"type\":\"object\"}"),
                    McpDiscoveredTool("system_diagnostics", "فحص موارد الذاكرة والنظام المحلية", "{\"type\":\"object\"}")
                ),
                exposedResources = listOf(
                    McpDiscoveredResource("workspace://manifest.json", "ملف إعدادات المشروع", "application/json")
                )
            ),
            McpServerDescriptor(
                id = "mcp_github_context",
                name = "GitHub Context MCP Server",
                endpointUri = "https://api.githubcopilot.com/mcp/",
                transportType = McpTransportType.HTTP_STREAM,
                health = HealthStatus.UNKNOWN,
                isEnabled = true,
                exposedTools = emptyList()
            )
        )

        // 4. Integrations - Accurately unconfigured until credentials provided
        _integrations.value = listOf(
            IntegrationDescriptor(
                id = "integ_google_drive",
                name = "Google Drive Workspace",
                serviceType = "GOOGLE_DRIVE",
                isConnected = false,
                accountIdentifier = null,
                health = HealthStatus.UNKNOWN,
                supportedOperations = listOf("READ_FILES", "SYNC_WORKSPACE", "EXPORT_DOCS"),
                requiredScopes = listOf("https://www.googleapis.com/auth/drive.readonly")
            ),
            IntegrationDescriptor(
                id = "integ_github",
                name = "GitHub Enterprise & Cloud",
                serviceType = "GITHUB",
                isConnected = false,
                accountIdentifier = null,
                health = HealthStatus.UNKNOWN,
                supportedOperations = listOf("LIST_REPOS", "FETCH_ISSUES", "PULL_REQUESTS"),
                requiredScopes = listOf("repo", "read:user")
            ),
            IntegrationDescriptor(
                id = "integ_dropbox",
                name = "Dropbox Storage",
                serviceType = "DROPBOX",
                isConnected = false,
                accountIdentifier = null,
                health = HealthStatus.UNKNOWN,
                supportedOperations = listOf("READ_FILES", "WRITE_BACKUP")
            )
        )

        registerMcpToolsInRegistry()
        registerSkillsInRegistry()
    }

    private fun loadPersistedConfigs() {
        if (extensionConfigDao == null) return
        coroutineScope.launch {
            try {
                val configs = extensionConfigDao.getConfigsByType("MCP_SERVER")
                if (configs.isNotEmpty()) {
                    val enabledMap = configs.associate { it.id to it.isEnabled }
                    _mcpServers.update { list ->
                        val known = list.map { it.id }.toSet()
                        // User-added servers survive a restart (UNKNOWN until verified).
                        val restored = configs
                            .filter { it.id !in known && USER_SERVER_ID.matches(it.id) }
                            .map {
                                McpServerDescriptor(
                                    id = it.id,
                                    name = it.name,
                                    endpointUri = it.endpointOrConfig,
                                    transportType = McpTransportType.HTTP_STREAM,
                                    isEnabled = it.isEnabled
                                )
                            }
                        list.map { s ->
                            enabledMap[s.id]?.let { s.copy(isEnabled = it) } ?: s
                        } + restored
                    }
                    registerMcpToolsInRegistry()
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                // Ignore failure and maintain defaults
            }
        }
    }

    /**
     * Registers REAL MCP tools in ComponentRegistry with actual JSON-RPC 2.0 network/in-process invocation.
     *
     * FIX F-11 (audit c03919d): tools are registered ONLY for servers whose
     * health is HEALTHY — i.e. after a successful real MCP handshake/
     * discovery (or the genuinely-local in-process bridge). Previously the
     * pre-declared tools of UNKNOWN-health servers were registered instantly,
     * fabricating capabilities that were never verified to exist.
     */
    private fun registerMcpToolsInRegistry() {
        // Unregister first: disabled, failed or removed tools must not stay callable.
        registeredMcpTools.forEach { componentRegistry.unregisterTool(it) }
        registeredMcpTools.clear()
        blockedExecutionTools.value = _mcpServers.value.filter { it.isEnabled && it.health == HealthStatus.HEALTHY }
            .flatMap { server -> server.exposedTools.filter { isExecutionClassTool(it.name, it.description) }.map { server.id to it.name } }
        for (server in _mcpServers.value) {
            if (!server.isEnabled) continue
            if (server.health != HealthStatus.HEALTHY) {
                // Unverified server — its declared tools stay UNREGISTERED
                // until pingAndDiscoverMcpServer() completes a real handshake.
                continue
            }
            // Execution-class tools (run a command, a script or code — under ANY name) are never
            // registered as generic agent-callable tools: code execution is reachable only through the
            // governed sandbox path (admission + content-bound approval + a trusted runner).
            for (mcpTool in server.exposedTools.filter { !isExecutionClassTool(it.name, it.description) }) {
                    val inferredCaps = when {
                        mcpTool.name.contains("read") || mcpTool.name.contains("list") -> setOf(CapabilityType.FILE_STORAGE, CapabilityType.FILE_READ, CapabilityType.MCP_INVOCATION, CapabilityType.TOOL_EXECUTION)
                        mcpTool.name.contains("diag") || mcpTool.name.contains("system") -> setOf(CapabilityType.SYSTEM_EXECUTION, CapabilityType.MCP_INVOCATION, CapabilityType.TOOL_EXECUTION)
                        mcpTool.name.contains("search") || mcpTool.name.contains("repo") -> setOf(CapabilityType.SEARCH, CapabilityType.CODE_ANALYSIS, CapabilityType.MCP_INVOCATION, CapabilityType.TOOL_EXECUTION)
                        else -> setOf(CapabilityType.MCP_INVOCATION, CapabilityType.TOOL_EXECUTION)
                    }
                    val toolAdapter = object : ToolPort {
                        override val declaration: ToolDeclaration = ToolDeclaration(
                            name = "${server.id}__${mcpTool.name}",
                            description = "[MCP: ${server.name}] ${mcpTool.description}",
                            providedCapabilities = inferredCaps,
                            networkRequirement = if (server.endpointUri.startsWith("inprocess://")) com.example.domain.core.capability.NetworkRequirement.LOCAL_ONLY else com.example.domain.core.capability.NetworkRequirement.ONLINE_ONLY,
                            locality = if (server.endpointUri.startsWith("inprocess://")) com.example.domain.core.capability.Locality.LOCAL_ON_DEVICE else com.example.domain.core.capability.Locality.REMOTE_CLOUD
                        )
                        override suspend fun execute(input: ToolInput): Outcome<ToolOutput, ToolFailure> {
                            return mcpClient.callTool(server, mcpTool.name, input.arguments)
                        }
                    }
                    componentRegistry.registerTool(toolAdapter)
                    registeredMcpTools.add(toolAdapter.declaration.name)
                }
        }
    }

    /**
     * Registers Executable Skills into ComponentRegistry.
     */
    private fun registerSkillsInRegistry() {
        for (skill in executableSkills) {
            val toolAdapter = object : ToolPort {
                override val declaration: ToolDeclaration = ToolDeclaration(
                    name = skill.skillId,
                    description = "تنفيذ مهارة مدمجة: ${skill.skillId}",
                    providedCapabilities = skill.providedCapabilities,
                    networkRequirement = com.example.domain.core.capability.NetworkRequirement.LOCAL_ONLY,
                    locality = com.example.domain.core.capability.Locality.LOCAL_ON_DEVICE
                )
                override suspend fun execute(input: ToolInput): Outcome<ToolOutput, ToolFailure> {
                    return when (val res = skill.execute(input.arguments)) {
                        is Outcome.Success -> Outcome.Success(ToolOutput(content = res.value))
                        is Outcome.Degraded -> Outcome.Degraded(
                            partialValue = res.partialValue?.let { ToolOutput(content = it) },
                            reason = res.reason,
                            diagnosticMessage = res.diagnosticMessage
                        )
                        is Outcome.Error -> Outcome.Error(
                            failure = ToolFailure.InternalExecutionError(res.diagnosticMessage),
                            diagnosticMessage = res.diagnosticMessage
                        )
                    }
                }
            }
            componentRegistry.registerTool(toolAdapter)
        }
    }


    suspend fun executeSkill(skillId: String, parameters: Map<String, Any?>): Outcome<String, String> {
        val skill = executableSkills.firstOrNull { it.skillId == skillId }
            ?: return Outcome.Error("المهارة المطلوبة غير مسجلة: $skillId")
        return skill.execute(parameters)
    }

    /**
     * Authenticates and verifies live integration with the target provider.
     */
    suspend fun verifyAndConnectIntegration(integrationId: String, token: String): Outcome<IntegrationDescriptor, String> {
        val descriptor = _integrations.value.firstOrNull { it.id == integrationId }
            ?: return Outcome.Error("التكامل غير موجود: $integrationId")

        val result = integrationGateway.verifyIntegration(descriptor, token)
        if (result is Outcome.Success) {
            val updated = result.value
            _integrations.update { list ->
                list.map { if (it.id == integrationId) updated else it }
            }
            persistExtensionConfig(updated.id, "INTEGRATION", updated.name, updated.serviceType, updated.isConnected, updated.isConnected, updated.health.name)
        }
        return result
    }

    /**
     * Pings and handshakes with an MCP Server to update its live tools and health status.
     */
    suspend fun pingAndDiscoverMcpServer(serverId: String): Outcome<McpServerDescriptor, String> {
        val server = _mcpServers.value.firstOrNull { it.id == serverId }
            ?: return Outcome.Error("خادم MCP غير موجود: $serverId")

        val result = mcpClient.discoverServer(server)
        // A failed check must not leave a stale HEALTHY status or stale tools.
        val updated = when (result) {
            is Outcome.Success -> result.value
            else -> server.copy(health = HealthStatus.UNAVAILABLE, exposedTools = emptyList())
        }
        if (server.isEnabled) {
            _mcpServers.update { list ->
                list.map { if (it.id == serverId) updated else it }
            }
            registerMcpToolsInRegistry()
            persistExtensionConfig(updated.id, "MCP_SERVER", updated.name, updated.endpointUri, updated.isEnabled, updated.health == HealthStatus.HEALTHY, updated.health.name)
        }
        return result
    }

    fun toggleSkill(skillId: String) {
        _skills.update { list ->
            list.map { s ->
                if (s.id == skillId) {
                    val newState = if (s.state == SkillState.ENABLED) SkillState.DISABLED else SkillState.ENABLED
                    val updated = s.copy(state = newState)
                    persistExtensionConfig(updated.id, "SKILL", updated.name, updated.category, newState == SkillState.ENABLED, true, "HEALTHY")
                    updated
                } else s
            }
        }
    }

    fun togglePlugin(pluginId: String) {
        _plugins.update { list ->
            list.map { p ->
                if (p.id == pluginId) {
                    val newState = if (p.state == PluginState.VERIFIED || p.state == PluginState.ENABLED) PluginState.DISABLED else PluginState.ENABLED
                    val updated = p.copy(state = newState)
                    persistExtensionConfig(updated.id, "PLUGIN", updated.name, updated.version, newState == PluginState.ENABLED, true, "HEALTHY")
                    updated
                } else p
            }
        }
    }

    fun toggleMcpServer(serverId: String) {
        _mcpServers.update { list ->
            list.map { s ->
                if (s.id == serverId) {
                    val updated = s.copy(isEnabled = !s.isEnabled)
                    persistExtensionConfig(updated.id, "MCP_SERVER", updated.name, updated.endpointUri, updated.isEnabled, updated.health == HealthStatus.HEALTHY, updated.health.name)
                    updated
                } else s
            }
        }
        registerMcpToolsInRegistry()
    }

    fun registerNewMcpServer(name: String, endpointUri: String, transport: McpTransportType = McpTransportType.HTTP_STREAM): String {
        // FIX F-11 (audit c03919d): a newly registered server starts with NO
        // exposed tools and UNKNOWN health. Previously it was instantly given
        // a fake "custom_mcp_query" tool as if it had been discovered. Real
        // tools appear only after a successful ping/discovery handshake.
        val newServer = McpServerDescriptor(
            id = "mcp_${System.currentTimeMillis()}",
            name = name,
            endpointUri = endpointUri,
            transportType = transport,
            health = if (endpointUri.startsWith("inprocess://")) HealthStatus.HEALTHY else HealthStatus.UNKNOWN,
            isEnabled = true,
            exposedTools = emptyList()
        )
        _mcpServers.update { it + newServer }
        registerMcpToolsInRegistry()
        persistExtensionConfig(newServer.id, "MCP_SERVER", newServer.name, newServer.endpointUri, true, newServer.health == HealthStatus.HEALTHY, newServer.health.name)
        return newServer.id
    }

    /** Stores (or, when blank, deletes) a server's bearer token in the Keystore vault. */
    suspend fun setMcpToken(serverId: String, token: String): Outcome<Unit, String> {
        val store = credentialStore
            ?: return Outcome.Error("مخزن الأسرار غير متاح — لم يُحفظ الرمز.")
        val alias = mcpTokenAlias(serverId)
        val outcome = if (token.isBlank()) store.deleteSecret(alias) else store.storeSecret(alias, token.trim())
        mcpClient.forget(serverId)
        // A new credential may belong to a different runner: trust must be re-given.
        store.deleteSecret(com.example.infrastructure.tools.SandboxRunnerTrust.alias(serverId))
        _mcpServers.update { list ->
            list.map {
                if (it.id == serverId) it.copy(health = HealthStatus.UNKNOWN, exposedTools = emptyList()) else it
            }
        }
        registerMcpToolsInRegistry()
        return outcome
    }

    private fun persistExtensionConfig(id: String, type: String, name: String, endpoint: String, isEnabled: Boolean, isConnected: Boolean, health: String) {
        if (extensionConfigDao == null) return
        coroutineScope.launch {
            try {
                extensionConfigDao.insertOrUpdateConfig(
                    ExtensionConfigEntity(
                        id = id,
                        type = type,
                        name = name,
                        endpointOrConfig = endpoint,
                        isEnabled = isEnabled,
                        isConnected = isConnected,
                        healthStatus = health,
                        authMetadataJson = null,
                        lastVerifiedEpochMs = System.currentTimeMillis()
                    )
                )
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                // Ignore non-fatal db save error
            }
        }
    }

    companion object {
        const val TERMINAL_TOOL = "run_command"

        /** Tool names that mean "run a command, a script or code on some machine". */
        private val EXECUTION_TOOL_NAME = Regex(
            """(?i)^(run_|exec|execute|shell|bash|zsh|sh$|cmd|command|terminal|console|python\d?$|node$|eval|repl|""" +
                """code_?interp|sandbox|subprocess|powershell|pwsh|script$|spawn|invoke_?(sh|shell|cmd|command|bash))"""
        )
        /** Descriptions that advertise command or code execution. */
        private val EXECUTION_TOOL_DESCRIPTION = Regex(
            """(?i)\b(run|runs|execute|executes|exec|eval|evaluates)\b[^.]{0,40}\b(command|commands|script|scripts|code)\b|shell command|arbitrary code|spawn\s+(a\s+)?(new\s+)?process"""
        )

        /** Whether an MCP tool is an execution-class tool and must stay out of the generic agent path. */
        fun isExecutionClassTool(name: String, description: String): Boolean =
            name == TERMINAL_TOOL || EXECUTION_TOOL_NAME.containsMatchIn(name.trim()) ||
                EXECUTION_TOOL_DESCRIPTION.containsMatchIn(description)

        /** Execution-class tools of the enabled servers, for the Extensions surface to explain. */
        val blockedExecutionTools = kotlinx.coroutines.flow.MutableStateFlow<List<Pair<String, String>>>(emptyList())
        private val USER_SERVER_ID = Regex("mcp_\\d+")
        fun mcpTokenAlias(serverId: String) = "mcp_token_$serverId"
    }
}
