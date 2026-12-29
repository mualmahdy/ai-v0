package com.example.domain.core.artifact

import com.example.domain.core.context.ResourceScope

/**
 * PHASE 5 (Contract V1.2 §4.3.1 / §7.4 — P5-F3 Security Gate): the typed,
 * NON-OPTIONAL access scope of the project Artifact Browser.
 *
 * The browser never calls a nullable-scope query: every browse / descriptor
 * / version-list / version-read / rollback request carries ONE of these,
 * and [com.example.application.artifacts.ArtifactService] verifies the
 * project belongs to [workspaceId] BEFORE running a query. A null or blank
 * scope cannot be constructed at all — "null never widens access" (§7.2.9)
 * is enforced by the type, not by a convention.
 *
 * [resourceScope] is the equivalent [ResourceScope.Project] the existing
 * scope rules already understand.
 */
data class ProjectArtifactAccess(
    val workspaceId: String,
    val projectId: Long
) {
    init {
        require(workspaceId.isNotBlank()) { "ProjectArtifactAccess: workspaceId must not be blank" }
        require(projectId > 0L) { "ProjectArtifactAccess: projectId must be a real project id" }
    }

    val resourceScope: ResourceScope.Project get() = ResourceScope.Project(workspaceId, projectId)
}

/**
 * PHASE 5 (§4.3.5): one page of a project's artifact listing. [nextCursor]
 * is non-null EXACTLY when more rows exist beyond this page (the service
 * fetches `limit + 1` rows to decide) — the UI never presents a truncated
 * page as the complete list.
 */
data class ArtifactPage(
    val items: List<ArtifactDescriptor>,
    val nextCursor: ArtifactPageCursor?
)

/**
 * Keyset cursor over the listing's STABLE order (updatedAtEpochMs DESC, id ASC):
 * the next page starts strictly after `(updatedAtEpochMs, id)`.
 */
data class ArtifactPageCursor(
    val updatedAtEpochMs: Long,
    val id: String
)
