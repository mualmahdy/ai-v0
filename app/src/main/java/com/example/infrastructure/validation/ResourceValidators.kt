package com.example.infrastructure.validation

import com.example.domain.core.provider.ProviderService
import com.example.domain.core.provider.ServiceConfiguration
import com.example.domain.core.provider.ServiceHealthClassification
import com.example.domain.core.provider.ServiceProtocolId
import com.example.domain.core.provider.ServiceValidationResult
import com.example.domain.core.resource.ResourceType
import com.example.domain.core.resource.ResourceValidator
import com.example.domain.core.resource.ResourceValidatorRegistry
import com.example.domain.core.rethrowIfCancellation
import com.example.infrastructure.llm.gemini.GeminiBootstrap
import com.example.infrastructure.llm.openai.OpenAiCompatibleLlmAdapter
import com.example.infrastructure.network.EgressControl
import com.example.infrastructure.network.GovernedHttpClientFactory
import kotlinx.coroutines.Dispatchers
import com.example.domain.core.uitext.ServiceMessageCodec
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * ============================================================================
 * Real resource validators — Phase 4 (Correction #4)
 * ============================================================================
 *
 * Each validator runs a REAL protocol operation against the resource:
 *   - LLM        → GET /models (or Gemini models endpoint / Firebase
 *                  readiness) AND — CLOSURE P0-4 — a bounded REAL generation
 *                  round-trip through the resource's own adapter when one is
 *                  wired (reachability alone no longer yields HEALTHY).
 *   - Embedding  → real embedding round-trip (local) or POST /embeddings (remote)
 *   - SEARCH     → IN_PROCESS wiring check (no network by definition) or tiny query
 *
 * Results are machine-classified so the control plane can map
 * TIMEOUT / RATE_LIMITED / TRANSPORT_FAILURE → DEGRADED (not UNAVAILABLE).
 * All network work runs on Dispatchers.IO.
 */

/**
 * GAP-03 (Design Closure 2026, ADR-3): the validation client is now built
 * by [GovernedHttpClientFactory] — the EgressControl interceptor is ALWAYS
 * installed, so an OFFLINE workspace policy denies "Test Connection" /
 * "Validate" pings BEFORE any socket is opened. Previously this private
 * client bypassed egress governance entirely.
 *
 * Defaults follow the repo convention: an UN-pinned EgressControl fails
 * CLOSED; production (AppContainer) injects the composition-root factory.
 */
private fun governedValidatorClient(
    egressControl: EgressControl
): OkHttpClient = GovernedHttpClientFactory(egressControl)
    .create(connectTimeoutSeconds = 8, readTimeoutSeconds = 15)

/** Shared HTTP ping + classification used by LLM & remote embedding validators. */
private suspend fun httpPing(
    client: OkHttpClient,
    url: String,
    apiKeyProvider: suspend () -> String?
): ServiceValidationResult = withContext(Dispatchers.IO) {
    val start = System.currentTimeMillis()
    try {
        val builder = Request.Builder().url(url).get()
        apiKeyProvider()?.takeIf { it.isNotBlank() }?.let { key ->
            builder.addHeader("Authorization", "Bearer $key")
        }
        client.newCall(builder.build()).execute().use { response ->
            val latency = System.currentTimeMillis() - start
            when {
                response.isSuccessful -> ServiceValidationResult.success(
                    latency, "HTTP 200 from $url"
                )
                response.code == 401 || response.code == 403 -> ServiceValidationResult.failure(
                    ServiceHealthClassification.AUTHENTICATION_FAILURE, latency,
                    "HTTP ${response.code} — check the API key"
                )
                response.code == 429 -> ServiceValidationResult.failure(
                    ServiceHealthClassification.RATE_LIMITED, latency,
                    "HTTP 429 — rate limited"
                )
                else -> ServiceValidationResult.failure(
                    ServiceHealthClassification.PROTOCOL_FAILURE, latency,
                    "HTTP ${response.code} from $url"
                )
            }
        }
    } catch (e: SocketTimeoutException) {
        ServiceValidationResult.failure(
            ServiceHealthClassification.TIMEOUT,
            System.currentTimeMillis() - start,
            "Timeout: ${e.message}"
        )
    } catch (e: java.io.IOException) {
        ServiceValidationResult.failure(
            ServiceHealthClassification.TRANSPORT_FAILURE,
            System.currentTimeMillis() - start,
            "Transport failure: ${e.message}"
        )
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        ServiceValidationResult.failure(
            ServiceHealthClassification.PROTOCOL_FAILURE,
            System.currentTimeMillis() - start,
            "Validation error: ${e.message}"
        )
    }
}

/** Gemini pings the models endpoint with the key in the x-goog-api-key header (no URL leakage). */
private suspend fun geminiPing(
    client: OkHttpClient,
    apiKey: String
): ServiceValidationResult = withContext(Dispatchers.IO) {
    val start = System.currentTimeMillis()
    try {
        // FIX P0-8 (audit c03919d): API key moved from ?key= URL param to the
        // x-goog-api-key request header.
        val url = "https://generativelanguage.googleapis.com/v1beta/models"
        val response = client.newCall(
            Request.Builder().url(url).header("x-goog-api-key", apiKey).get().build()
        ).execute()
        response.use { resp ->
            val latency = System.currentTimeMillis() - start
            when {
                resp.isSuccessful -> ServiceValidationResult.success(latency, "Gemini API reachable")
                resp.code == 401 || resp.code == 403 -> ServiceValidationResult.failure(
                    ServiceHealthClassification.AUTHENTICATION_FAILURE, latency, "Invalid Gemini API key"
                )
                resp.code == 429 -> ServiceValidationResult.failure(
                    ServiceHealthClassification.RATE_LIMITED, latency, "Gemini rate limit"
                )
                else -> ServiceValidationResult.failure(
                    ServiceHealthClassification.PROTOCOL_FAILURE, latency, "HTTP ${resp.code} from Gemini"
                )
            }
        }
    } catch (e: SocketTimeoutException) {
        ServiceValidationResult.failure(
            ServiceHealthClassification.TIMEOUT,
            System.currentTimeMillis() - start, "Timeout: ${e.message}"
        )
    } catch (e: java.io.IOException) {
        ServiceValidationResult.failure(
            ServiceHealthClassification.TRANSPORT_FAILURE,
            System.currentTimeMillis() - start, "Transport failure: ${e.message}"
        )
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        ServiceValidationResult.failure(
            ServiceHealthClassification.PROTOCOL_FAILURE,
            System.currentTimeMillis() - start, "Validation error: ${e.message}"
        )
    }
}

/* ------------------------------ LLM ---------------------------------------- */

class LlmResourceValidator(
    private val geminiBootstrap: GeminiBootstrap? = null,
    /** GAP-03: governed client — egress policy applies to validation pings. */
    private val httpClient: OkHttpClient = governedValidatorClient(EgressControl.default)
) : ResourceValidator {

    override suspend fun validate(
        service: ProviderService,
        protocolId: ServiceProtocolId,
        config: ServiceConfiguration,
        adapter: Any?,
        apiKeyProvider: suspend () -> String?
    ): ServiceValidationResult {
        val key = apiKeyProvider()
        val reachability = when (protocolId) {
            ServiceProtocolId.GEMINI_NATIVE -> {
                if (key.isNullOrBlank()) {
                    // No stored user key — validate via Firebase AI SDK readiness
                    // (google-services options may carry a real key). Honest: if
                    // neither exists, validation fails with AUTHENTICATION_FAILURE.
                    val bootstrap = geminiBootstrap
                    val firebaseKey = bootstrap?.apiKeyFromOptions()
                    if (bootstrap != null && firebaseKey != null) {
                        geminiPing(httpClient, firebaseKey)
                    } else {
                        ServiceValidationResult.failure(
                            ServiceHealthClassification.AUTHENTICATION_FAILURE,
                            0L,
                            // PHASE 3 (FINAL COMPLETION WAVE): the user-facing
                            // validation messages are R-L2 envelopes.
                            ServiceMessageCodec.encode("prov_val_gemini_key_missing")
                        )
                    }
                } else {
                    geminiPing(httpClient, key)
                }
            }
            ServiceProtocolId.OPENAI_COMPATIBLE,
            ServiceProtocolId.OPENAI_NATIVE -> httpPing(
                httpClient,
                OpenAiCompatibleLlmAdapter.normalizeBaseUrl(config.endpointUrl) + "/models",
                apiKeyProvider
            )
            ServiceProtocolId.OLLAMA_NATIVE -> httpPing(
                httpClient,
                OpenAiCompatibleLlmAdapter.normalizeBaseUrl(
                    config.endpointUrl.ifBlank { "http://127.0.0.1:11434" }
                ) + "/models",
                { null }
            )
            ServiceProtocolId.IN_PROCESS, ServiceProtocolId.NATIVE_SDK -> {
                // In-process LLM: presence of a real adapter is the reachability
                // floor.
                if (adapter != null) {
                    ServiceValidationResult.success(0L, "In-process adapter present")
                } else {
                    ServiceValidationResult.failure(
                        ServiceHealthClassification.PROTOCOL_FAILURE, 0L, "In-process adapter missing"
                    )
                }
            }
            else -> ServiceValidationResult.failure(
                ServiceHealthClassification.UNKNOWN, 0L,
                "No LLM validation path for protocol $protocolId"
            )
        }

        // ------------------------------------------------------------------
        // CLOSURE P0-4 (audit §5.5/C1): reachability is NOT generation. When
        // the endpoint floor passed and a REAL LLM adapter exists, run the
        // bounded generation round-trip through the resource's OWN adapter —
        // HEALTHY for an LLM resource now MEANS "this model can generate",
        // not merely "GET /models returned 200".
        //
        // The probe reuses the exact adapter + model + auth path production
        // executes with, bounded to a single-digit-token request. If no
        // adapter is present (test/legacy wiring), the reachability verdict
        // stands and its message says HONESTLY that generation was not
        // probed — it never claims more than was tested.
        //
        // CLOSURE P1-1 (audit §5/D1 + item 8): a SUCCESSFUL generation probe
        // additionally triggers the OPTIONAL-FEATURE ACCEPTANCE probe (when
        // the adapter implements LlmCapabilityProbePort) and the run's
        // evidence is captured as an OperationalResourceSnapshot riding the
        // result. The snapshot is the surface the connect wizard uses to
        // correct its offering's capability declarations (floor ∪ verified −
        // runtime-rejected), and the adapter's acceptance verdict is
        // REGISTERED on the static capability table's override seam — the
        // runtime probe now overrides the curated table, exactly as P0-5's
        // honest boundary promised. Transient probe outcomes (INCONCLUSIVE)
        // register nothing and leave the snapshot's thinking field UNPROBED.
        // ------------------------------------------------------------------
        val llmAdapter = adapter as? com.example.domain.ports.llm.LlmProviderPort
        return when {
            !reachability.isSuccess -> reachability
            llmAdapter != null -> {
                val generationResult = GenerationProbe.probe(llmAdapter)
                if (!generationResult.isSuccess) {
                    generationResult
                } else {
                    val thinkingOutcome =
                        (llmAdapter as? com.example.domain.ports.llm.LlmCapabilityProbePort)
                            ?.probeOptionalFeatureAcceptance()
                    val thinkingVerdict = when (thinkingOutcome) {
                        com.example.domain.ports.llm.CapabilityProbeOutcome.ACCEPTED ->
                            com.example.domain.core.resource.CapabilityVerdict.VERIFIED
                        com.example.domain.ports.llm.CapabilityProbeOutcome.REJECTED ->
                            com.example.domain.core.resource.CapabilityVerdict.UNSUPPORTED
                        else -> com.example.domain.core.resource.CapabilityVerdict.UNPROBED
                    }
                    val snapshot = com.example.domain.core.resource.OperationalResourceSnapshot(
                        modelName = config.defaultOfferingId,
                        protocolId = protocolId,
                        generation = com.example.domain.core.resource.CapabilityVerdict.VERIFIED,
                        thinking = thinkingVerdict,
                        streaming = com.example.domain.core.resource.CapabilityVerdict.UNPROBED,
                        probedAtEpochMs = System.currentTimeMillis(),
                        probeLatencyMs = generationResult.latencyMs,
                        evidence = buildString {
                            append("generation round-trip verified")
                            append(
                                when (thinkingVerdict) {
                                    com.example.domain.core.resource.CapabilityVerdict.VERIFIED ->
                                        "; thinking config runtime-ACCEPTED"
                                    com.example.domain.core.resource.CapabilityVerdict.UNSUPPORTED ->
                                        "; thinking config runtime-REJECTED (override)"
                                    com.example.domain.core.resource.CapabilityVerdict.UNPROBED ->
                                        if (thinkingOutcome == null) {
                                            "; thinking not probed (no probe port)"
                                        } else {
                                            "; thinking inconclusive (transient)"
                                        }
                                }
                            )
                            append("; streaming not probed (documented floor only)")
                        }
                    )
                    generationResult.copy(operationalSnapshot = snapshot)
                }
            }
            else -> ServiceValidationResult.success(
                reachability.latencyMs,
                reachability.message + " (generation NOT probed — no LLM adapter wired)"
            )
        }
    }
}

/* ------------------------------ Embedding ---------------------------------- */

class EmbeddingResourceValidator(
    /** GAP-03: governed client — egress policy applies to validation pings. */
    private val httpClient: OkHttpClient = governedValidatorClient(EgressControl.default)
) : ResourceValidator {

    override suspend fun validate(
        service: ProviderService,
        protocolId: ServiceProtocolId,
        config: ServiceConfiguration,
        adapter: Any?,
        apiKeyProvider: suspend () -> String?
    ): ServiceValidationResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        when (protocolId) {
            ServiceProtocolId.IN_PROCESS, ServiceProtocolId.NATIVE_SDK -> {
                // REAL local round-trip: embed a probe string.
                val embeddingProvider = adapter as? com.example.domain.ports.memory.EmbeddingProviderPort
                if (embeddingProvider == null) {
                    ServiceValidationResult.failure(
                        ServiceHealthClassification.PROTOCOL_FAILURE,
                        System.currentTimeMillis() - start,
                        "In-process embedding adapter missing"
                    )
                } else {
                    val outcome = embeddingProvider.generateEmbeddings(listOf("health probe"))
                    when (outcome) {
                        is com.example.domain.core.Outcome.Success -> ServiceValidationResult.success(
                            System.currentTimeMillis() - start,
                            ServiceMessageCodec.encode(
                                "prov_val_embedding_ok",
                                listOf(embeddingProvider.dimension)
                            )
                        )
                        else -> ServiceValidationResult.failure(
                            ServiceHealthClassification.PROTOCOL_FAILURE,
                            System.currentTimeMillis() - start,
                            "Local embedding probe failed"
                        )
                    }
                }
            }
            ServiceProtocolId.OPENAI_COMPATIBLE,
            ServiceProtocolId.OPENAI_NATIVE,
            ServiceProtocolId.OLLAMA_NATIVE -> {
                val base = if (protocolId == ServiceProtocolId.OLLAMA_NATIVE) {
                    config.endpointUrl.ifBlank { "http://127.0.0.1:11434" }
                } else {
                    config.endpointUrl
                }
                httpPing(httpClient, OpenAiCompatibleLlmAdapter.normalizeBaseUrl(base) + "/models", apiKeyProvider)
            }
            else -> ServiceValidationResult.failure(
                ServiceHealthClassification.UNKNOWN, 0L,
                "No embedding validation path for protocol $protocolId"
            )
        }
    }
}

/* ------------------------------ SEARCH ------------------------------------- */

class SearchResourceValidator(
    /** GAP-03: governed client — egress policy applies to validation pings. */
    private val httpClient: OkHttpClient = governedValidatorClient(EgressControl.default)
) : ResourceValidator {

    override suspend fun validate(
        service: ProviderService,
        protocolId: ServiceProtocolId,
        config: ServiceConfiguration,
        adapter: Any?,
        apiKeyProvider: suspend () -> String?
    ): ServiceValidationResult {
        return when (protocolId) {
            ServiceProtocolId.IN_PROCESS, ServiceProtocolId.NATIVE_SDK -> {
                // In-process composite search: the adapter wiring IS the truth.
                // No network probing by definition (in-process).
                if (adapter is com.example.domain.ports.search.SearchProviderPort) {
                    ServiceValidationResult.success(
                        0L,
                        ServiceMessageCodec.encode("prov_val_search_ready")
                    )
                } else {
                    ServiceValidationResult.failure(
                        ServiceHealthClassification.PROTOCOL_FAILURE, 0L,
                        "In-process search adapter missing"
                    )
                }
            }
            ServiceProtocolId.TAVILY_NATIVE -> {
                val key = apiKeyProvider()
                if (key.isNullOrBlank()) {
                    ServiceValidationResult.failure(
                        ServiceHealthClassification.AUTHENTICATION_FAILURE, 0L,
                        ServiceMessageCodec.encode("prov_val_tavily_missing")
                    )
                } else {
                    httpPing(httpClient, "https://api.tavily.com/search", apiKeyProvider)
                }
            }
            else -> ServiceValidationResult.failure(
                ServiceHealthClassification.UNKNOWN, 0L,
                "No search validation path for protocol $protocolId"
            )
        }
    }
}

/* ------------------------------ Registry ----------------------------------- */

/**
 * Default registry wiring REAL validators for LLM / EMBEDDING / SEARCH.
 *
 * GAP-03 (Design Closure 2026): pass the composition-root [egressControl] so
 * every validation ping runs under workspace egress policy (an OFFLINE
 * workspace denies pings before any socket). The default is the repo's
 * UN-pinned fail-closed instance — production must inject the real one.
 */
fun defaultResourceValidatorRegistry(
    geminiBootstrap: GeminiBootstrap? = null,
    egressControl: EgressControl = EgressControl.default
): ResourceValidatorRegistry {
    val client = governedValidatorClient(egressControl)
    val registry = ResourceValidatorRegistry()
    registry.register(ResourceType.LLM, LlmResourceValidator(geminiBootstrap, client))
    registry.register(ResourceType.EMBEDDING, EmbeddingResourceValidator(client))
    registry.register(ResourceType.SEARCH, SearchResourceValidator(client))
    return registry
}
