package com.example.application.provider

import com.example.domain.core.Outcome
import com.example.domain.core.capability.CapabilityType
import com.example.domain.core.provider.HealthStatus
import com.example.domain.core.provider.Provider
import com.example.domain.core.provider.ProviderService
import com.example.domain.core.provider.ServiceConfiguration
import com.example.domain.core.provider.ServiceHealthClassification
import com.example.domain.core.provider.ServiceHealthRecord
import com.example.domain.core.uitext.ServiceMessageCodec
import com.example.domain.core.provider.ServiceProtocolCompatibility
import com.example.domain.core.provider.ServiceProtocolId
import com.example.domain.core.provider.ServiceType
import com.example.domain.core.provider.ServiceValidationResult
import com.example.domain.core.provider.offering.OfferingType
import com.example.domain.core.provider.offering.ServiceOffering
import com.example.domain.core.resource.ResourceId
import com.example.domain.core.resource.ResourceIdScheme
import com.example.domain.core.resource.ResourceLifecycleState
import com.example.domain.core.resource.ResourceRecord
import com.example.domain.core.resource.ResourceValidatorRegistry
import com.example.domain.core.rethrowIfCancellation
import com.example.domain.ports.provider.OfferingRepository
import com.example.domain.ports.provider.ProviderRepository
import com.example.domain.ports.provider.ProviderServiceRepository
import com.example.domain.ports.provider.SecureCredentialStoragePort
import com.example.domain.ports.provider.ServiceConfigurationRepository
import com.example.domain.ports.provider.ServiceHealthRepository
import com.example.domain.ports.provider.UserPreferenceRepository
import com.example.domain.ports.resource.ResourceRecordRepository
import com.example.domain.core.provider.preference.UserResourcePreference
import com.example.application.resource.RuntimeAdapterResolver
import com.example.domain.core.resource.ResourceType
import com.example.infrastructure.mcp.McpAdapter
import com.example.infrastructure.mcp.McpAdapterPort
import com.example.infrastructure.provider.ProtocolAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ============================================================================
 * ProviderControlPlaneService — Authoritative Runtime Path (Phase 4)
 * ============================================================================
 *
 * This class IS the generalized provider control plane. The legacy
 * ProviderConfiguration → ProviderCategory → ProviderFlavor path has been
 * removed. All operations go through:
 *
 *   Provider → ProviderService → ServiceProtocol → ServiceConfiguration
 *           → ProtocolAdapterFactory → Discovery → ServiceOffering
 *           → Materialize → Validate → ResourceRecord → ResourceRegistry
 *
 * Lifecycle operations (all EXPLICIT user actions — no automatic network
 * calls on save per Correction #10):
 *
 *   1. createProvider(provider)                    — pure persistence
 *   2. addService(service)                         — pure persistence
 *   3. saveConfiguration(config)                   — pure persistence
 *   4. testServiceConnection(configId)             — explicit real protocol op
 *   5. discoverOfferings(serviceId)                — explicit network discovery
 *   6. materializeResource(provider, service, offering) — REGISTERED/false/UNKNOWN
 *   7. validateResource(resourceId)                — real validation → ENABLED/true/HEALTHY
 *   8. enableResource / disableResource
 *   9. ensureBootstrapDefaults()                   — first-run local seed (no network)
 */
class ProviderControlPlaneService(
    private val providerRepository: ProviderRepository,
    private val serviceRepository: ProviderServiceRepository,
    private val configurationRepository: ServiceConfigurationRepository,
    private val healthRepository: ServiceHealthRepository,
    private val offeringRepository: OfferingRepository,
    private val resourceRecordRepository: ResourceRecordRepository,
    private val userPreferenceRepository: UserPreferenceRepository,
    private val secureCredentialStorage: SecureCredentialStoragePort,
    private val adapterFactory: ProtocolAdapterFactory,
    private val validatorRegistry: ResourceValidatorRegistry,
    /** EGRESS ENFORCEMENT: the shared, composition-root-owned guard. */
    private val egressControl: com.example.infrastructure.network.EgressControl =
        com.example.infrastructure.network.EgressControl.default,
    /**
     * FIX F-1/F-2/F-3 (audit c03919d): the authoritative RuntimeAdapterResolver
     * used by ExecutionService. Every materialized/validated resource adapter is
     * REGISTERED here and UNREGISTERED on disable/delete — previously adapters
     * were deposited into a private map that nothing consumed, so every LLM /
     * search / embedding execution failed with AdapterNotFound.
     */
    private val runtimeAdapterResolver: RuntimeAdapterResolver? = null,
    /**
     * CLOSURE P1-1 (audit §5/D1): the operational capability snapshot store.
     * validateResource is its ONLY writer — validation is the only place
     * runtime capability evidence exists (generation round-trip + optional-
     * feature acceptance probe). When null (legacy/test wiring), snapshots
     * still ride the ServiceValidationResult back to the caller but are not
     * retained for later readers — an honest degradation, never a fabrication.
     */
    private val operationalSnapshotStore: OperationalResourceSnapshotStore? = null,
    /**
     * CLOSURE FINAL STAGE (§5/item 3 — A4): SUPERVISED default scope. A
     * plain Job() root meant one unguarded bootstrap failure
     * (launchBootstrapDefaults runs unguarded Room work) poisoned the
     * scope permanently — every later launch started already-cancelled.
     */
    private val scope: CoroutineScope =
        CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
) {

    /**
     * GOVERNANCE PHASE — capability radar evidence sink. Late-bound by the
     * AppContainer (same late-bound-var pattern as delegationExecutor): the
     * control plane turns provider/resource lifecycle transitions into REAL
     * radar evidence — no second event bus, no fabricated observations.
     */
    var radarEvidenceSink: ((com.example.domain.core.radar.CapabilityEvidence) -> Unit)? = null

    /**
     * GOVERNANCE PHASE — economic governance bridge: offering pricing
     * discovered/persisted here becomes a versioned PricingEntry (MODEL
     * scope overrides provider/service). Late-bound by the AppContainer.
     */
    var pricingPublisher: ((com.example.domain.core.budget.PricingEntry) -> Unit)? = null

    /**
     * GAP-03 (Design Closure 2026, ADR-3): the discovery factory is now
     * CONSTRUCTOR-INJECTED with this control plane's egress authority —
     * the globally mutable static `DiscoveryAdapterFactory.egressControl`
     * (assignable by ANY code, contradicting the instance-injection design)
     * is removed. Discovery dialing remains fail-closed: every request is
     * checked against workspace egress policy BEFORE any byte leaves the
     * device.
     */
    private val discoveryAdapterFactory =
        com.example.infrastructure.provider.DiscoveryAdapterFactory(egressControl = egressControl)

    /**
     * GAP-03 (Design Closure 2026, ADR-3): governed HTTP client factory for
     * MCP adapter sessions (EgressControl interceptor always installed).
     */
    private val governedHttpClientFactory =
        com.example.infrastructure.network.GovernedHttpClientFactory(egressControl = egressControl)

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    /** Adapters currently registered in memory, keyed by ResourceId. */
    private val adapters = mutableMapOf<ResourceId, Any>()
    /** McpAdapterPort sessions, keyed by serviceId (one session per MCP service). */
    private val mcpSessions = mutableMapOf<String, McpAdapterPort>()

    // ========================================================================
    // Provider / Service / Configuration persistence (no network)
    // ========================================================================

    /** Continuous flow of all providers (used by UI to render the providers list). */
    val allProvidersFlow: Flow<List<Provider>> = providerRepository.observeProviders()

    /** Continuous flow of all services. */
    val allServicesFlow: Flow<List<ProviderService>> = serviceRepository.observeAllServices()

    /** Continuous flow of all configurations. */
    val allConfigurationsFlow: Flow<List<ServiceConfiguration>> =
        configurationRepository.observeAllConfigurations()

    /** Continuous flow of all materialized resources. */
    val allResourcesFlow: Flow<List<ResourceRecord>> = resourceRecordRepository.observeAllResources()

    suspend fun getProviderById(id: String): Provider? = providerRepository.getProviderById(id)

    suspend fun getServicesForProvider(providerId: String): List<ProviderService> =
        serviceRepository.getServicesForProvider(providerId)

    suspend fun getServiceById(id: String): ProviderService? = serviceRepository.getServiceById(id)

    suspend fun getCurrentConfigurationForService(serviceId: String): ServiceConfiguration? =
        configurationRepository.getCurrentConfigurationForService(serviceId)

    suspend fun getOfferingsForService(serviceId: String): List<ServiceOffering> =
        offeringRepository.findOfferingsForService(serviceId)

    suspend fun listResources(): List<ResourceRecord> = resourceRecordRepository.getAllResources()

    /**
     * Persist a new or updated Provider. Pure persistence — no network calls.
     */
    suspend fun createProvider(provider: Provider): Outcome<Unit, String> =
        providerRepository.saveProvider(provider)

    suspend fun renameProvider(id: String, newName: String): Outcome<Unit, String> {
        val existing = providerRepository.getProviderById(id)
            ?: return Outcome.Error("PROVIDER_NOT_FOUND", "Provider $id not found")
        val updated = existing.copy(name = newName, updatedAtEpochMs = System.currentTimeMillis())
        return providerRepository.saveProvider(updated)
    }

    suspend fun deleteProvider(id: String): Outcome<Unit, String> {
        // Cascade: delete all services, configurations, offerings, resources.
        val services = serviceRepository.getServicesForProvider(id)
        for (svc in services) {
            deleteService(svc.id)
        }
        return providerRepository.deleteProvider(id)
    }

    suspend fun toggleProvider(id: String, isEnabled: Boolean): Outcome<Unit, String> =
        providerRepository.toggleProvider(id, isEnabled)

    /**
     * Persist a new ProviderService with explicit ServiceType↔Protocol compatibility
     * check (Correction #5). Saving a service is pure persistence — no network calls.
     */
    suspend fun addService(service: ProviderService): Outcome<Unit, String> {
        for (protoCode in service.supportedProtocolIds) {
            val proto = ServiceProtocolId.fromCode(protoCode)
                ?: return Outcome.Error(
                    "UNKNOWN_PROTOCOL",
                    "Unknown protocol id '$protoCode' in service ${service.id}"
                )
            if (!ServiceProtocolCompatibility.isCompatible(service.serviceType, proto)) {
                return Outcome.Error(
                    "INCOMPATIBLE_PROTOCOL",
                    "Protocol $proto is not compatible with ${service.serviceType} services"
                )
            }
        }
        return serviceRepository.saveService(service)
    }

    suspend fun deleteService(serviceId: String): Outcome<Unit, String> {
        // Cascade: delete configurations, health records, offerings, resources.
        // FIX F-1: unregister every runtime adapter owned by this service's
        // resources BEFORE the records disappear (previously they leaked in the resolver).
        resourceRecordRepository.getAllResources()
            .filter { it.serviceId == serviceId }
            .forEach { record ->
                adapters.remove(record.resourceId)
                runtimeAdapterResolver?.unregister(record.resourceId)
            }
        configurationRepository.deleteConfigurationsForService(serviceId)
        offeringRepository.clearForService(serviceId)
        resourceRecordRepository.deleteResourcesForService(serviceId)
        mcpSessions.remove(serviceId)
        return serviceRepository.deleteService(serviceId)
    }

    suspend fun toggleService(id: String, isEnabled: Boolean): Outcome<Unit, String> =
        serviceRepository.toggleService(id, isEnabled)

    /**
     * Register (insert-or-replace) a ServiceOffering explicitly — the user-driven
     * path used by the "Connect Provider" wizard when the offering (model/endpoint)
     * is chosen manually rather than discovered from the network.
     */
    suspend fun registerOffering(offering: ServiceOffering): Outcome<Unit, String> {
        offeringRepository.registerOffering(offering)
        return Outcome.Success(Unit)
    }

    /**
     * Save (insert-or-replace) a ServiceConfiguration. Pure persistence — no
     * network calls (Correction #10). The repository bumps `configurationVersion`
     * atomically (Correction #3) and verifies the service exists.
     */
    suspend fun saveConfiguration(config: ServiceConfiguration): Outcome<Unit, String> =
        configurationRepository.saveConfiguration(config)

    suspend fun deleteConfiguration(id: String): Outcome<Unit, String> =
        configurationRepository.deleteConfiguration(id)

    suspend fun toggleConfiguration(id: String, isEnabled: Boolean): Outcome<Unit, String> =
        configurationRepository.toggleConfiguration(id, isEnabled)

    /**
     * Store the secret API key for a ServiceConfiguration via the
     * `SecureCredentialStoragePort`. The `authAlias` on the configuration
     * is the storage key.
     */
    suspend fun storeSecret(authAlias: String, secret: String): Outcome<Unit, String> =
        secureCredentialStorage.storeSecret(authAlias, secret)

    suspend fun getSecret(authAlias: String): String? = when (
        val outcome = secureCredentialStorage.getSecret(authAlias)
    ) {
        is Outcome.Success -> outcome.value
        else -> null
    }

    // ========================================================================
    // Test / Discover / Materialize / Validate (explicit user actions)
    // ========================================================================

    /**
     * Test a ServiceConfiguration by running the appropriate ResourceValidator
     * (Correction #4) against the corresponding adapter. Saves the result as a
     * `ServiceHealthRecord` (Correction #2). Does NOT create or update any
     * `ResourceRecord` — the test is at the *service-configuration* level.
     */
    suspend fun testServiceConnection(configId: String): Outcome<ServiceValidationResult, String> {
        val config = configurationRepository.getConfigurationById(configId)
            ?: return Outcome.Error("CONFIG_NOT_FOUND", "Configuration $configId not found")
        val service = serviceRepository.getServiceById(config.serviceId)
            ?: return Outcome.Error("SERVICE_NOT_FOUND", "Service ${config.serviceId} not found")
        val apiKeyProvider: suspend () -> String? = { getSecret(config.authAlias ?: config.id) }
        val adapter = createAdapterFor(service, config, apiKeyProvider)
            ?: return Outcome.Error(
                "ADAPTER_CREATION_FAILED",
                "Failed to create adapter for (${service.serviceType}, ${config.protocolId})"
            )
        val resourceType = ResourceValidatorRegistry.serviceTypeToResourceType(service.serviceType)
        val validator = validatorRegistry.get(resourceType)
            ?: return Outcome.Error("VALIDATOR_NOT_FOUND", "No validator registered for $resourceType")
        val result = withContext(Dispatchers.IO) {
            validator.validate(service, config.protocolId, config, adapter, apiKeyProvider)
        }

        // Persist as ServiceHealthRecord (Correction #2)
        val healthRecord = ServiceHealthRecord(
            id = "hrec_${config.id}_${System.currentTimeMillis()}",
            serviceConfigurationId = config.id,
            healthStatus = classificationToHealth(result),
            lastHealthClassification = result.classification,
            lastValidatedEpochMs = System.currentTimeMillis(),
            lastLatencyMs = result.latencyMs,
            lastErrorMessage = if (result.isSuccess) null else result.message,
            validatedAtEpochMs = System.currentTimeMillis()
        )
        healthRepository.saveHealthRecord(healthRecord)

        return Outcome.Success(result)
    }

    /**
     * Discover offerings for a service. Per Correction #9: this produces
     * `ServiceOffering`s but does NOT create `ResourceRecord`s. The user must
     * separately call `materializeResource(...)` to create a runtime resource.
     */
    suspend fun discoverOfferings(serviceId: String): Outcome<List<ServiceOffering>, String> {
        val service = serviceRepository.getServiceById(serviceId)
            ?: return Outcome.Error("SERVICE_NOT_FOUND", "Service $serviceId not found")
        val config = configurationRepository.getCurrentConfigurationForService(serviceId)
            ?: return Outcome.Error("NO_CONFIG", "No configuration for service $serviceId")
        val apiKeyProvider: suspend () -> String? = { getSecret(config.authAlias ?: config.id) }

        return when (service.serviceType) {
            ServiceType.LLM, ServiceType.EMBEDDING ->
                discoverLlmOrEmbeddingOfferings(service, config, apiKeyProvider)
            ServiceType.MCP -> discoverMcpToolOfferings(service, config)
            else -> Outcome.Success(emptyList())
        }
    }

    /**
     * STAGE 7 (wizard pre-creation discovery — "show the user everything
     * available BEFORE anything is created"): probes a candidate
     * (serviceType, protocol, endpoint, key) combination through the SAME
     * discovery adapter the post-creation path uses, against TRANSIENT
     * in-memory service/configuration instances.
     *
     * PERSISTENCE-FREE BY CONSTRUCTION: nothing is written — no provider,
     * no service, no configuration, no offering rows. The caller receives
     * the discovered [ServiceOffering]s purely to SHOW the user what the
     * endpoint+key actually expose (ids, descriptions, context windows,
     * the honestly-derived capabilities). A failed probe is an honest
     * [Outcome.Error] with the real reason — never an empty success.
     */
    suspend fun probeOfferings(
        serviceType: ServiceType,
        protocolId: ServiceProtocolId,
        endpointUrl: String,
        apiKey: String?
    ): Outcome<List<ServiceOffering>, String> {
        if (endpointUrl.isBlank()) {
            // PHASE 3 (FINAL COMPLETION WAVE): the probe channel's user-facing
            // errors are R-L2 envelopes (the display seam resolves them).
            return Outcome.Error(
                "BLANK_ENDPOINT",
                ServiceMessageCodec.encode("prov_cp_blank_endpoint")
            )
        }
        val transientService = ProviderService(
            id = "probe_transient",
            providerId = "probe_transient",
            name = "probe",
            serviceType = serviceType,
            supportedProtocolIds = listOf(protocolId.code),
            isEnabled = true
        )
        val transientConfig = ServiceConfiguration(
            id = "probe_transient_cfg",
            serviceId = transientService.id,
            protocolId = protocolId,
            endpointUrl = endpointUrl,
            defaultOfferingId = "",
            authAlias = null,
            isEnabled = true,
            isDefault = true
        )
        return try {
            withContext(Dispatchers.IO) {
                discoveryAdapterFactory.discover(
                    transientService,
                    transientConfig
                ) { apiKey?.takeIf { it.isNotBlank() } }
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Outcome.Error(
                "PROBE_EXCEPTION",
                ServiceMessageCodec.encode("prov_cp_probe_exception", listOf(e.message ?: ""))
            )
        }
    }

    private suspend fun discoverLlmOrEmbeddingOfferings(
        service: ProviderService,
        config: ServiceConfiguration,
        apiKeyProvider: suspend () -> String?
    ): Outcome<List<ServiceOffering>, String> {
        // Dynamic discovery via the appropriate discovery adapter (runs on IO).
        // Per Correction #9 / Phase 4: produces ServiceOfferings but NOT ResourceRecords.
        return try {
            val discovery = withContext(Dispatchers.IO) {
                discoveryAdapterFactory
                    .discover(service, config, apiKeyProvider)
            }
            when (discovery) {
                is Outcome.Success -> {
                    val offerings = discovery.value
                    for (o in offerings) {
                        offeringRepository.registerOffering(o)
                        // GOVERNANCE PHASE: discovery evidence + pricing entries
                        // for every offering that publishes prices.
                        registerOfferingPricing(o, service.providerId, service.id)
                    }
                    // Model discovery evidence for the service's capability class
                    val cap = when (service.serviceType) {
                        ServiceType.LLM -> CapabilityType.LLM_GENERATION
                        ServiceType.EMBEDDING -> CapabilityType.EMBEDDING
                        else -> null
                    }
                    if (cap != null && offerings.isNotEmpty()) {
                        emitRadarEvidence(
                            capability = cap,
                            source = com.example.domain.core.radar.EvidenceSource.MODEL_DISCOVERY,
                            outcome = com.example.domain.core.radar.EvidenceOutcome.SUCCESS,
                            providerId = service.providerId,
                            serviceId = service.id,
                            detail = "اكتُشف ${offerings.size} عرضاً للمزود."
                        )
                    }
                    Outcome.Success(offerings)
                }
                is Outcome.Degraded -> Outcome.Success(discovery.partialValue ?: emptyList())
                is Outcome.Error -> Outcome.Error(discovery.failure.toString(), discovery.diagnosticMessage)
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Outcome.Error("DISCOVERY_FAILED", "Discovery failed: ${e.message}")
        }
    }

    private suspend fun discoverMcpToolOfferings(
        service: ProviderService,
        config: ServiceConfiguration
    ): Outcome<List<ServiceOffering>, String> {
        val session = getOrCreateMcpSession(service, config)
        return when (val outcome = session.discoverTools()) {
            is Outcome.Success -> registerMcpToolOfferings(service, outcome.value)
            is Outcome.Degraded -> registerMcpToolOfferings(service, outcome.partialValue ?: emptyList())
            is Outcome.Error -> Outcome.Error(outcome.failure.toString(), outcome.diagnosticMessage)
        }
    }

    private suspend fun registerMcpToolOfferings(
        service: ProviderService,
        tools: List<com.example.domain.core.extension.McpDiscoveredTool>
    ): Outcome<List<ServiceOffering>, String> {
        val offerings = tools.map { tool ->
            ServiceOffering(
                id = tool.name,
                serviceId = service.id,
                offeringType = OfferingType.TOOL,
                name = tool.name,
                description = tool.description,
                supportedCapabilities = setOf(
                    CapabilityType.MCP_INVOCATION,
                    CapabilityType.TOOL_EXECUTION
                ),
                isLocal = false,
                isAvailable = true,
                discoveredEpochMs = System.currentTimeMillis(),
                discoverySource = "MCP_TOOLS_LIST"
            )
        }
        for (o in offerings) {
            offeringRepository.registerOffering(o)
        }
        return Outcome.Success(offerings)
    }

    /**
     * Materialize a ServiceOffering into a ResourceRecord (Correction #9).
     * Creates a ResourceRecord at REGISTERED/runtimeSupported=false/UNKNOWN
     * state. The user must then call `validateResource(resourceId)` to
     * promote it to ENABLED/true/HEALTHY.
     *
     * Per Corrections #2/#3 (Phase 3): ResourceId is built from stable immutable
     * IDs (providerId/serviceId/offeringId) via `ResourceIdScheme`.
     */
    suspend fun materializeResource(
        providerId: String,
        serviceId: String,
        offeringId: String
    ): Outcome<ResourceRecord, String> {
        val provider = providerRepository.getProviderById(providerId)
            ?: return Outcome.Error("PROVIDER_NOT_FOUND", "Provider $providerId not found")
        val service = serviceRepository.getServiceById(serviceId)
            ?: return Outcome.Error("SERVICE_NOT_FOUND", "Service $serviceId not found")
        val offering = offeringRepository.getOffering(offeringId)
            ?: return Outcome.Error("OFFERING_NOT_FOUND", "Offering $offeringId not found")
        val config = configurationRepository.getCurrentConfigurationForService(serviceId)
            ?: return Outcome.Error("NO_CONFIG", "No configuration for service $serviceId")

        val resourceType = ResourceValidatorRegistry.serviceTypeToResourceType(service.serviceType)
        val resourceId = ResourceIdScheme.forOffering(
            providerId = provider.id,
            serviceId = service.id,
            offeringType = offering.offeringType,
            offeringId = offering.id
        )

        // If a ResourceRecord already exists for this resourceId, return it as-is.
        // The user can re-validate by calling validateResource(resourceId) again.
        val existing = resourceRecordRepository.getResourceById(resourceId)
        if (existing != null) {
            return Outcome.Success(existing)
        }

        // Create the adapter and register it in memory (so validateResource can use it)
        val apiKeyProvider: suspend () -> String? = { getSecret(config.authAlias ?: config.id) }
        val adapter = createAdapterFor(service, config, apiKeyProvider, offering.id)
            ?: return Outcome.Error(
                "ADAPTER_CREATION_FAILED",
                "Failed to create adapter for (${service.serviceType}, ${config.protocolId})"
            )
        adapters[resourceId] = adapter
        // FIX F-1: bridge the adapter into the authoritative RuntimeAdapterResolver
        // so ExecutionService can actually resolve it (previously: private map only).
        registerAdapterInResolver(resourceId, resourceType, adapter)

        // Build the ResourceRecord at REGISTERED/false/UNKNOWN — never fabricate (Correction #1)
        val record = offering.toResourceRecord(
            resourceId = resourceId,
            providerId = provider.id,
            resourceType = resourceType,
            configurationVersion = config.configurationVersion
        )
        resourceRecordRepository.saveResource(record)

        // GOVERNANCE PHASE: (a) radar evidence for every capability the new
        // resource contributes (NEUTRAL — provisioning observed, not success);
        // (b) pricing entry when the offering carries published prices.
        record.capabilities.forEach { cap ->
            emitRadarEvidence(
                capability = cap,
                source = com.example.domain.core.radar.EvidenceSource.RESOURCE_LIFECYCLE,
                outcome = com.example.domain.core.radar.EvidenceOutcome.NEUTRAL,
                providerId = provider.id,
                serviceId = service.id,
                resourceId = resourceId.value,
                detail = "تم تجسيد المورد من العرض '${offering.name}' (REGISTERED)."
            )
        }
        registerOfferingPricing(offering, provider.id, service.id)
        return Outcome.Success(record)
    }

    /**
     * Validate a materialized ResourceRecord (Correction #9, Correction #4).
     * Runs the appropriate ResourceValidator against the corresponding adapter
     * and updates the record's `runtimeSupported`, `healthStatus`, and
     * `lifecycleState`. On success, the record becomes ENABLED/true/HEALTHY
     * and is usable by DecisionService.
     */
    suspend fun validateResource(resourceId: ResourceId): Outcome<ServiceValidationResult, String> {
        val record = resourceRecordRepository.getResourceById(resourceId)
            ?: return Outcome.Error("RESOURCE_NOT_FOUND", "Resource $resourceId not found")
        val service = serviceRepository.getServiceById(record.serviceId)
            ?: return Outcome.Error("SERVICE_NOT_FOUND", "Service ${record.serviceId} not found")
        val config = configurationRepository.getCurrentConfigurationForService(record.serviceId)
            ?: return Outcome.Error("NO_CONFIG", "No configuration for service ${record.serviceId}")

        val apiKeyProvider: suspend () -> String? = { getSecret(config.authAlias ?: config.id) }

        // Re-create the adapter if it is not in memory (e.g. after app restart).
        val adapter = adapters[resourceId]
            ?: createAdapterFor(service, config, apiKeyProvider, record.metadata["offeringId"])
                ?: return Outcome.Error(
                    "ADAPTER_NOT_FOUND",
                    "No adapter could be created for $resourceId"
                )
        if (adapters[resourceId] == null) {
            adapters[resourceId] = adapter
        }
        // FIX F-1: (re-)bridge the adapter into the resolver (covers app-restart paths).
        registerAdapterInResolver(resourceId, record.resourceType, adapter)

        val validator = validatorRegistry.get(record.resourceType)
            ?: return Outcome.Error("VALIDATOR_NOT_FOUND", "No validator for ${record.resourceType}")

        val result = withContext(Dispatchers.IO) {
            validator.validate(service, config.protocolId, config, adapter, apiKeyProvider)
        }

        // CLOSURE P1-1: record the operational capability snapshot (the
        // run's PROVEN capability evidence) on the store — keyed to THIS
        // resource, merged with any previous run's verdicts.
        result.operationalSnapshot
            ?.withResourceId(resourceId.value)
            ?.let { keyed -> operationalSnapshotStore?.record(keyed) }

        // Update ResourceRecord per validation result
        val newLifecycle = if (result.isSuccess) ResourceLifecycleState.ENABLED
            else ResourceLifecycleState.REGISTERED
        val newHealth = classificationToHealth(result)
        val newRuntimeSupported = result.isSuccess

        resourceRecordRepository.updateRuntimeState(
            resourceId = resourceId,
            lifecycleState = newLifecycle,
            runtimeSupported = newRuntimeSupported,
            healthStatus = newHealth
        )

        // GOVERNANCE PHASE: validation is a REAL runtime observation — it is
        // exactly the runtime-validated dimension the radar derives from.
        record.capabilities.forEach { cap ->
            emitRadarEvidence(
                capability = cap,
                source = com.example.domain.core.radar.EvidenceSource.HEALTH_CHECK,
                outcome = if (result.isSuccess) com.example.domain.core.radar.EvidenceOutcome.SUCCESS
                    else com.example.domain.core.radar.EvidenceOutcome.FAILURE,
                providerId = record.providerId,
                serviceId = record.serviceId,
                resourceId = resourceId.value,
                detail = "تحقق المورد: ${if (result.isSuccess) "ناجح" else "فاشل"} — ${result.message.take(120)}"
            )
        }
        return Outcome.Success(result)
    }

    /**
     * Disable a materialized resource: set lifecycle to DISABLED. Does not
     * delete the ResourceRecord — it can be re-validated later.
     */
    suspend fun disableResource(resourceId: ResourceId): Outcome<Unit, String> {
        val record = resourceRecordRepository.getResourceById(resourceId)
            ?: return Outcome.Error("RESOURCE_NOT_FOUND", "Resource $resourceId not found")
        resourceRecordRepository.updateRuntimeState(
            resourceId = resourceId,
            lifecycleState = ResourceLifecycleState.DISABLED,
            runtimeSupported = record.runtimeSupported,
            healthStatus = record.healthStatus
        )
        // FIX F-1: unregister the runtime adapter when the resource is disabled so
        // the resolver can no longer resolve it (previously the stale adapter stayed).
        adapters.remove(resourceId)
        runtimeAdapterResolver?.unregister(resourceId)
        // GOVERNANCE PHASE: explicit operator action = DISABLED evidence.
        record.capabilities.forEach { cap ->
            emitRadarEvidence(
                capability = cap,
                source = com.example.domain.core.radar.EvidenceSource.OPERATOR_ACTION,
                outcome = com.example.domain.core.radar.EvidenceOutcome.NEUTRAL,
                providerId = record.providerId,
                serviceId = record.serviceId,
                resourceId = resourceId.value,
                detail = "عطّل المشغّل المورد (DISABLED)."
            )
        }
        return Outcome.Success(Unit)
    }

    /**
     * Enable a previously-validated (or materialized) resource.
     */
    suspend fun enableResource(resourceId: ResourceId): Outcome<Unit, String> {
        val record = resourceRecordRepository.getResourceById(resourceId)
            ?: return Outcome.Error("RESOURCE_NOT_FOUND", "Resource $resourceId not found")
        // Only allow enable if the resource was previously runtimeSupported
        if (!record.runtimeSupported) {
            return Outcome.Error(
                "NOT_VALIDATED",
                "Resource $resourceId must be validated before enabling"
            )
        }
        // FIX F-1: re-create the runtime adapter after an app restart (the in-memory
        // adapters map is empty) so an ENABLED resource is actually resolvable.
        if (adapters[resourceId] == null || runtimeAdapterResolver != null) {
            val service = serviceRepository.getServiceById(record.serviceId)
            val config = configurationRepository.getCurrentConfigurationForService(record.serviceId)
            if (service != null && config != null) {
                val apiKeyProvider: suspend () -> String? = { getSecret(config.authAlias ?: config.id) }
                val adapter = createAdapterFor(service, config, apiKeyProvider, record.metadata["offeringId"])
                if (adapter != null) {
                    adapters[resourceId] = adapter
                    registerAdapterInResolver(resourceId, record.resourceType, adapter)
                }
            }
        }
        resourceRecordRepository.updateRuntimeState(
            resourceId = resourceId,
            lifecycleState = ResourceLifecycleState.ENABLED,
            runtimeSupported = record.runtimeSupported,
            healthStatus = record.healthStatus
        )
        return Outcome.Success(Unit)
    }

    /**
     * Permanently delete a materialized resource.
     */
    suspend fun deleteResource(resourceId: ResourceId): Outcome<Unit, String> {
        adapters.remove(resourceId)
        // FIX F-1: remove from the authoritative resolver as well.
        runtimeAdapterResolver?.unregister(resourceId)
        resourceRecordRepository.deleteResource(resourceId)
        return Outcome.Success(Unit)
    }

    /**
     * GOVERNANCE PHASE — emits one real radar evidence observation through the
     * late-bound sink (no-op when unwired, e.g. in unit tests).
     */
    private fun emitRadarEvidence(
        capability: CapabilityType,
        source: com.example.domain.core.radar.EvidenceSource,
        outcome: com.example.domain.core.radar.EvidenceOutcome,
        providerId: String?,
        serviceId: String?,
        resourceId: String? = null,
        detail: String
    ) {
        val sink = radarEvidenceSink ?: return
        sink(
            com.example.domain.core.radar.CapabilityEvidence(
                id = "ev_${java.util.UUID.randomUUID()}",
                capabilityKey = capability.code,
                source = source,
                outcome = outcome,
                timestampEpochMs = System.currentTimeMillis(),
                confidence = 0.85f,
                providerId = providerId,
                serviceId = serviceId,
                resourceId = resourceId,
                detail = detail
            )
        )
    }

    /**
     * GOVERNANCE PHASE — publishes an offering's published prices as a
     * MODEL-scope PricingEntry (micro-USD per million tokens, provenance
     * MODEL_DISCOVERY). Offerings without prices publish NOTHING (billing
     * class stays UNKNOWN — never guessed).
     */
    private fun registerOfferingPricing(
        offering: ServiceOffering,
        providerId: String,
        serviceId: String
    ) {
        val publisher = pricingPublisher ?: return
        val inputUsdPerMillion = offering.pricingInputTokensPerMillion ?: return
        val outputUsdPerMillion = offering.pricingOutputTokensPerMillion ?: inputUsdPerMillion
        publisher(
            com.example.domain.core.budget.PricingEntry(
                id = "price:${providerId}:${serviceId}:${offering.id}:${offering.discoveredEpochMs}",
                scope = com.example.domain.core.budget.PricingScope.MODEL,
                providerId = providerId,
                serviceId = serviceId,
                modelId = offering.id,
                inputPricePerMillion = com.example.domain.core.budget.MoneyAmount.of(
                    (inputUsdPerMillion * 1_000_000.0).toLong(), "USD"
                ),
                outputPricePerMillion = com.example.domain.core.budget.MoneyAmount.of(
                    (outputUsdPerMillion * 1_000_000.0).toLong(), "USD"
                ),
                billingClass = com.example.domain.core.budget.BillingClass.UNKNOWN,
                pricingVersion = "discovery-${offering.discoveredEpochMs}",
                effectiveFromEpochMs = offering.discoveredEpochMs,
                provenance = offering.discoverySource
            )
        )
    }

    /**
     * Get the in-memory adapter for a resourceId. Used by ExecutionService /
     * RuntimeAdapterResolver to execute a DecisionRecord.
     */
    fun getAdapter(resourceId: ResourceId): Any? = adapters[resourceId]

    /**
     * FIX F-1: registers a control-plane-created adapter into the authoritative
     * RuntimeAdapterResolver consumed by ExecutionService, keyed by exact
     * ResourceId and resource type. Type-safe: an adapter that does not
     * implement the port for its resource type is NOT registered (explicit
     * mismatch stays visible instead of failing later at call time).
     */
    private fun registerAdapterInResolver(
        resourceId: ResourceId,
        resourceType: ResourceType,
        adapter: Any
    ) {
        val resolver = runtimeAdapterResolver ?: return
        when (resourceType) {
            ResourceType.LLM ->
                (adapter as? com.example.domain.ports.llm.LlmProviderPort)?.let {
                    resolver.registerLlmAdapter(resourceId, it)
                }
            ResourceType.SEARCH ->
                (adapter as? com.example.domain.ports.search.SearchProviderPort)?.let {
                    resolver.registerSearchAdapter(resourceId, it)
                }
            ResourceType.EMBEDDING ->
                (adapter as? com.example.domain.ports.memory.EmbeddingProviderPort)?.let {
                    resolver.registerEmbeddingAdapter(resourceId, it)
                }
            ResourceType.TOOL ->
                (adapter as? com.example.domain.ports.tools.ToolPort)?.let {
                    resolver.registerToolAdapter(resourceId, it)
                }
            // STORAGE / INTEGRATION resources have no runtime execution adapter
            // yet — nothing to register (explicit, honest).
            else -> Unit
        }
    }

    /**
     * FIX F-1 (app-restart survival): re-creates and registers runtime adapters
     * for every persisted ENABLED/ACTIVE resource. The in-memory adapters map
     * is lost on process death; without this restore the resolver stays empty
     * after every restart and all executions fail with AdapterNotFound.
     *
     * Called from [launchBootstrapDefaults] and from AppContainer.bootstrapRuntime().
     */
    suspend fun restoreAdaptersForPersistedResources() {
        val resolver = runtimeAdapterResolver ?: return
        for (record in resourceRecordRepository.getAllResources()) {
            if (record.lifecycleState != ResourceLifecycleState.ENABLED &&
                record.lifecycleState != ResourceLifecycleState.ACTIVE
            ) continue
            if (adapters.containsKey(record.resourceId)) continue
            val service = serviceRepository.getServiceById(record.serviceId) ?: continue
            val config = configurationRepository.getCurrentConfigurationForService(record.serviceId) ?: continue
            val apiKeyProvider: suspend () -> String? = { getSecret(config.authAlias ?: config.id) }
            val adapter = createAdapterFor(service, config, apiKeyProvider, record.metadata["offeringId"]) ?: continue
            adapters[record.resourceId] = adapter
            registerAdapterInResolver(record.resourceId, record.resourceType, adapter)
        }
    }

    /**
     * Set a user resource preference (planning hint only — never execution authority).
     */
    suspend fun setResourcePreference(serviceType: ServiceType, resourceId: ResourceId): Outcome<Unit, String> {
        userPreferenceRepository.setPreference(
            UserResourcePreference(
                serviceType = serviceType,
                preferredResourceId = resourceId
            )
        )
        return Outcome.Success(Unit)
    }

    // ========================================================================
    // First-run bootstrap (local-only, NO automatic network — Correction #10)
    // ========================================================================

    /**
     * Seeds the equivalent of the legacy default providers on FIRST RUN only:
     *
     *   - Provider "google"        + Gemini LLM service/config/offering
     *     → materialized at REGISTERED (honest: needs the user's API key to
     *       validate before it becomes usable — no fabricated health).
     *
     *   - Provider "local"         + in-process embedding service
     *     → materialized AND validated locally (zero network) so RAG works
     *       out of the box, exactly like the legacy default embedding.
     *
     *   - Provider "multi_source"  + in-process search service
     *     → materialized and validated (in-process wiring) so decision-time
     *       SEARCH candidates exist out of the box.
     *
     * Idempotent: stable String ids mean re-running on an existing database
     * finds the rows and does nothing.
     */
    suspend fun ensureBootstrapDefaults() {
        // ---- Local embedding (default out-of-the-box, parity with legacy) ----
        if (providerRepository.getProviderById("local") == null) {
            createProvider(
                Provider(
                    id = "local",
                    name = "المحرك المحلي (On-Device)",
                    description = "مزوّد مدمج للتضمين الدلالي والبحث المركّب — يعمل دون اتصال",
                    isLocal = true,
                    isEnabled = true
                )
            )
        }
        if (serviceRepository.getServiceById("local_embedding") == null) {
            addService(
                ProviderService(
                    id = "local_embedding",
                    providerId = "local",
                    name = "محرك التضمين المحلي",
                    serviceType = ServiceType.EMBEDDING,
                    supportedProtocolIds = listOf(ServiceProtocolId.IN_PROCESS.code),
                    isEnabled = true
                )
            )
        }
        if (configurationRepository.getCurrentConfigurationForService("local_embedding") == null) {
            saveConfiguration(
                ServiceConfiguration(
                    id = "cfg_local_embedding",
                    serviceId = "local_embedding",
                    protocolId = ServiceProtocolId.IN_PROCESS,
                    endpointUrl = "in-process://local-embedding",
                    defaultOfferingId = "local-128",
                    isEnabled = true,
                    isDefault = true
                )
            )
        }
        if (offeringRepository.getOffering("local-128") == null) {
            offeringRepository.registerOffering(
                ServiceOffering(
                    id = "local-128",
                    serviceId = "local_embedding",
                    offeringType = OfferingType.MODEL,
                    name = "Local Deterministic 128d",
                    description = "تضمين محلي حتمي 128-بُعد",
                    supportedCapabilities = setOf(
                        CapabilityType.EMBEDDING,
                        CapabilityType.MEMORY_RETRIEVAL
                    ),
                    isLocal = true,
                    isAvailable = true,
                    discoverySource = "BOOTSTRAP"
                )
            )
        }
        val embeddingResource = materializeResource("local", "local_embedding", "local-128")
        if (embeddingResource is Outcome.Success) {
            // Real local validation (no network) — promotes to ENABLED/HEALTHY.
            validateResource(embeddingResource.value.resourceId)
        }

        // ---- Multi-source search (default out-of-the-box) ----
        if (providerRepository.getProviderById("multi_source") == null) {
            createProvider(
                Provider(
                    id = "multi_source",
                    name = "البحث متعدد المصادر",
                    description = "محرّك بحث مركّب يدمج عدة مصادر رسمية",
                    isLocal = false,
                    isEnabled = true
                )
            )
        }
        if (serviceRepository.getServiceById("multi_source_search") == null) {
            addService(
                ProviderService(
                    id = "multi_source_search",
                    providerId = "multi_source",
                    name = "بحث الويب المركّب",
                    serviceType = ServiceType.SEARCH,
                    supportedProtocolIds = listOf(ServiceProtocolId.IN_PROCESS.code),
                    isEnabled = true
                )
            )
        }
        if (configurationRepository.getCurrentConfigurationForService("multi_source_search") == null) {
            saveConfiguration(
                ServiceConfiguration(
                    id = "cfg_multi_source_search",
                    serviceId = "multi_source_search",
                    protocolId = ServiceProtocolId.IN_PROCESS,
                    endpointUrl = "in-process://multi-source-search",
                    defaultOfferingId = "multi_source",
                    isEnabled = true,
                    isDefault = true
                )
            )
        }
        if (offeringRepository.getOffering("multi_source") == null) {
            offeringRepository.registerOffering(
                ServiceOffering(
                    id = "multi_source",
                    serviceId = "multi_source_search",
                    offeringType = OfferingType.ENDPOINT,
                    name = "Multi-Source Composite Search",
                    description = "بحث مركّب متعدد المصادر",
                    supportedCapabilities = setOf(CapabilityType.SEARCH),
                    isLocal = false,
                    isAvailable = true,
                    discoverySource = "BOOTSTRAP"
                )
            )
        }
        val searchResource = materializeResource("multi_source", "multi_source_search", "multi_source")
        if (searchResource is Outcome.Success) {
            // In-process wiring validation — no network.
            validateResource(searchResource.value.resourceId)
        }

        // ---- Google Gemini (LLM) — registered honestly, validated only with a key ----
        if (providerRepository.getProviderById("google") == null) {
            createProvider(
                Provider(
                    id = "google",
                    name = "Google DeepMind",
                    description = "نماذج Gemini عبر Firebase AI SDK",
                    websiteUrl = "https://ai.google.dev",
                    isLocal = false,
                    isEnabled = true
                )
            )
        }
        if (serviceRepository.getServiceById("google_gemini") == null) {
            addService(
                ProviderService(
                    id = "google_gemini",
                    providerId = "google",
                    name = "خدمة Gemini للتوليد",
                    serviceType = ServiceType.LLM,
                    supportedProtocolIds = listOf(ServiceProtocolId.GEMINI_NATIVE.code),
                    isEnabled = true
                )
            )
        }
        if (configurationRepository.getCurrentConfigurationForService("google_gemini") == null) {
            saveConfiguration(
                ServiceConfiguration(
                    id = "cfg_google_gemini",
                    serviceId = "google_gemini",
                    protocolId = ServiceProtocolId.GEMINI_NATIVE,
                    endpointUrl = "https://generativelanguage.googleapis.com",
                    defaultOfferingId = "gemini-2.5-flash",
                    authAlias = "gemini_api_key",
                    isEnabled = true,
                    isDefault = true
                )
            )
        }
        if (offeringRepository.getOffering("gemini-2.5-flash") == null) {
            offeringRepository.registerOffering(
                ServiceOffering(
                    id = "gemini-2.5-flash",
                    serviceId = "google_gemini",
                    offeringType = OfferingType.MODEL,
                    name = "Gemini 2.5 Flash",
                    description = "نموذج Gemini السريع متعدد الوسائط",
                    contextWindowTokens = 1_048_576,
                    // GAP-25 (Design Closure 2026, honest capability
                    // declarations): REASONING + STREAMING are UNVERIFIED
                    // bootstrap defaults — no probe has ever demonstrated
                    // them for this offering; the record stays REGISTERED
                    // (honest availability) until a real validation runs.
                    // Kept because decision-engine contracts filter
                    // offerings by these capabilities; actual VERIFICATION
                    // is deferred to the ADR-6 redesign track.
                    supportedCapabilities = setOf(
                        CapabilityType.LLM_GENERATION,
                        CapabilityType.REASONING,
                        CapabilityType.STREAMING
                    ),
                    isLocal = false,
                    isAvailable = true,
                    discoverySource = "BOOTSTRAP"
                )
            )
        }
        // Materialize (REGISTERED — honest). Validation happens when the user
        // stores an API key and presses "Validate" (explicit network action).
        if (resourceRecordRepository.getResourceById(
                ResourceIdScheme.forOffering(
                    "google", "google_gemini", OfferingType.MODEL, "gemini-2.5-flash"
                )
            ) == null
        ) {
            materializeResource("google", "google_gemini", "gemini-2.5-flash")
        }
    }

    /**
     * Launches [ensureBootstrapDefaults] in the control plane scope (used by
     * the AppContainer/ViewModel at startup), then restores runtime adapters
     * for every persisted ENABLED resource (FIX F-1: restart survival).
     */
    fun launchBootstrapDefaults() {
        // A4: guarded — an unguarded Room failure here previously failed the
        // plain-Job root and poisoned every future launch on the scope.
        scope.launch {
            runCatching {
                ensureBootstrapDefaults()
                restoreAdaptersForPersistedResources()
            }.onFailure { failure ->
                System.err.println(
                    "PROVIDER_BOOTSTRAP_DEFAULTS_FAILED: " +
                            "${failure::class.simpleName}: ${failure.message?.take(200)}"
                )
            }
        }
    }

    // ========================================================================
    // Adapter creation helpers
    // ========================================================================

    private fun createAdapterFor(
        service: ProviderService,
        config: ServiceConfiguration,
        apiKeyProvider: suspend () -> String?,
        offeringId: String? = null
    ): Any? {
        return when (service.serviceType) {
            ServiceType.LLM -> adapterFactory.createLlmAdapter(
                service = service,
                protocolId = config.protocolId,
                config = config,
                apiKeyProvider = apiKeyProvider,
                offeringModelId = offeringId
            )
            ServiceType.SEARCH -> adapterFactory.createSearchAdapter(
                service = service,
                protocolId = config.protocolId,
                config = config,
                apiKeyProvider = apiKeyProvider
            )
            ServiceType.EMBEDDING -> adapterFactory.createEmbeddingAdapter(
                service = service,
                protocolId = config.protocolId,
                config = config,
                apiKeyProvider = apiKeyProvider,
                offeringModelId = offeringId
            )
            ServiceType.MCP -> getOrCreateMcpSession(service, config)
            ServiceType.IMAGE_GENERATION, ServiceType.SPEECH, ServiceType.VECTOR_STORE -> null
        }
    }

    private fun getOrCreateMcpSession(
        service: ProviderService,
        config: ServiceConfiguration
    ): McpAdapterPort {
        return mcpSessions.getOrPut(service.id) {
            // GAP-03 (Design Closure 2026, ADR-3): the session's HTTP client is
            // built by the governed factory (EgressControl interceptor always
            // installed — an OFFLINE workspace denies MCP calls before any
            // socket). The previously injected-but-never-used McpClient dead
            // parameter is gone (see McpAdapter).
            //
            // MCP EGRESS SCOPE: the adapter ALSO receives the control plane's
            // egress authority so it stamps the pinned ExecutionScope onto
            // every outbound MCP request (initialize, notifications/
            // initialized, tools/list, tools/call) — execution-bound
            // governance, identical instance to the one governing the client.
            McpAdapter(
                serviceId = service.id,
                config = config,
                egressControl = egressControl,
                client = governedHttpClientFactory.create(
                    connectTimeoutSeconds = 10,
                    readTimeoutSeconds = 30
                ),
                apiKeyProvider = { getSecret(config.authAlias ?: config.id) }
            )
        }
    }

    private fun classificationToHealth(result: ServiceValidationResult): HealthStatus {
        return if (result.isSuccess) HealthStatus.HEALTHY
        else if (result.classification == ServiceHealthClassification.TIMEOUT ||
            result.classification == ServiceHealthClassification.RATE_LIMITED ||
            result.classification == ServiceHealthClassification.TRANSPORT_FAILURE
        ) HealthStatus.DEGRADED
        else HealthStatus.UNAVAILABLE
    }
}
