package net.nemerosa.ontrack.extension.stash.client

import tools.jackson.databind.JsonNode
import net.nemerosa.ontrack.common.BaseException
import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.stash.model.BitbucketProject
import net.nemerosa.ontrack.extension.stash.model.BitbucketRepository
import net.nemerosa.ontrack.extension.stash.model.StashConfiguration
import net.nemerosa.ontrack.extension.stash.scm.BitbucketServerPR
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.extension.support.client.restClientBuilder
import org.springframework.core.io.ByteArrayResource
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.util.LinkedMultiValueMap
import org.springframework.util.MultiValueMap
import org.springframework.web.client.HttpClientErrorException.Conflict
import org.springframework.web.client.HttpClientErrorException.NotFound
import org.springframework.web.client.RestClient
import org.springframework.web.client.body
import java.time.LocalDateTime


/**
 * Reference at https://docs.atlassian.com/bitbucket-server/rest/5.16.0/bitbucket-rest.html
 */
class BitbucketClientImpl(
    private val configuration: StashConfiguration,
    private val maxCommits: Int,
    private val template: RestClient = basicAuthTemplate(configuration),
) : BitbucketClient {

    override val projects: List<BitbucketProject>
        get() = template.get().uri("/rest/api/1.0/projects?limit=1000").retrieve().body(ProjectsResponse::class.java)?.values
            ?: emptyList()

    override fun getRepositories(project: BitbucketProject): List<BitbucketRepository> =
        template.get().uri("/rest/api/1.0/projects/${project.key}/repos?limit=1000").retrieve().body(RepositoriesResponse::class.java)
            ?.values
            ?.map {
                BitbucketRepository(
                    project = project.key,
                    repository = it.slug
                )
            }
            ?: emptyList()

    override fun getRepositoryLastModified(repo: BitbucketRepository): LocalDateTime? =
        template.get().uri("/rest/api/1.0/projects/${repo.project}/repos/${repo.repository}/last-modified?at=HEAD").retrieve().body(RepositoryLastModifiedResponse::class.java)
            ?.latestCommit?.authorTimestamp
            ?.let { timestamp -> Time.from(timestamp) }

    override fun createBranch(repo: BitbucketRepository, source: String, target: String): String =
        template.post()
            .uri("/rest/api/1.0/projects/${repo.project}/repos/${repo.repository}/branches")
            .body(
                mapOf(
                    "name" to target,
                    "startPoint" to source,
                )
            )
            .retrieve()
            .body(CreateBranchResponse::class.java)
            ?.latestCommit
            ?: throw BitbucketServerCannotCreateBranchException()

    override fun deleteBranch(repo: BitbucketRepository, branch: String) {
        // Cleaning pending PRs
        declinePendingPRs(repo, branch)
        // Deleting the branch
        val request = mapOf(
            "name" to "refs/heads/$branch"
        )
        template.method(HttpMethod.DELETE)
            .uri("/rest/branch-utils/latest/projects/${repo.project}/repos/${repo.repository}/branches")
            .accept(MediaType.APPLICATION_JSON)
            .body(request)
            .retrieve()
            .toBodilessEntity()
    }

    private fun declinePendingPRs(repo: BitbucketRepository, branch: String) {
        // Get open pull requests from the branch
        val response = template.get().uri("/rest/api/1.0/projects/${repo.project}/repos/${repo.repository}/pull-requests?state=OPEN&direction=OUTGOING&at=refs/heads/$branch").retrieve().body<PendingPRsResponse>()!!
        // Declining all PRs
        response.values.forEach { pr ->
            template.post()
                .uri("/rest/api/1.0/projects/${repo.project}/repos/${repo.repository}/pull-requests/${pr.id}/decline")
                .body(
                    mapOf(
                        "version" to pr.version,
                    )
                )
                .retrieve()
                .body<JsonNode>()!!
        }
    }

    override fun isBranchExisting(repo: BitbucketRepository, branch: String): Boolean {
        val response = template.get().uri("/rest/api/1.0/projects/${repo.project}/repos/${repo.repository}/branches?filterText=${branch}").retrieve().body<FindBranchesResponse>()!!
        return response.values.any { it.displayId == branch }
    }

    override fun getBranchesForCommit(
        repo: BitbucketRepository,
        commit: String
    ): List<String> {
        val response = template.get().uri("/rest/branch-utils/1.0/projects/${repo.project}/repos/${repo.repository}/branches/info/${commit}").retrieve().body<BranchInfoCommitResponse>()!!
        return response.values.filter { it.type == "BRANCH" }.map { it.displayId }
    }

    override fun geBranchLastCommit(repo: BitbucketRepository, branch: String): String? {
        if (isBranchExisting(repo, branch)) {
            val response = template.get().uri("/rest/api/1.0/projects/${repo.project}/repos/${repo.repository}/commits?limit=1&until=refs/heads/${branch}").retrieve().body<GetBranchLastCommitResponse>()!!
            return response.values.firstOrNull()?.id
        } else {
            return null
        }
    }

    override fun download(repo: BitbucketRepository, branch: String?, path: String): ByteArray? =
        try {
            var uri = "/rest/api/1.0/projects/${repo.project}/repos/${repo.repository}/raw/$path"
            if (!branch.isNullOrBlank()) {
                uri += "?at=$branch"
            }
            template.get().uri(uri).retrieve().body<ByteArray>()
        } catch (_: NotFound) {
            null
        }

    override fun upload(
        repo: BitbucketRepository,
        branch: String,
        commit: String,
        path: String,
        content: ByteArray,
        message: String
    ) {
        val body: MultiValueMap<String, Any> = LinkedMultiValueMap()
        body.add("branch", branch)
        body.add("content", ByteArrayResource(content))
        body.add("message", message)
        if (commit.isNotBlank()) {
            body.add("sourceCommitId", commit)
        }

        template.put()
            .uri("/rest/api/latest/projects/${repo.project}/repos/${repo.repository}/browse/$path")
            .contentType(MediaType.MULTIPART_FORM_DATA)
            .body(body)
            .retrieve()
            .toBodilessEntity()
    }

    override fun createPR(
        repo: BitbucketRepository,
        title: String,
        head: String,
        base: String,
        body: String,
        reviewers: List<String>,
    ): BitbucketServerPR =
        template.post()
            .uri("/rest/api/latest/projects/${repo.project}/repos/${repo.repository}/pull-requests")
            .body(mapOf(
                "title" to title,
                "description" to body,
                "fromRef" to mapOf(
                    "id" to "refs/heads/$head"
                ),
                "toRef" to mapOf(
                    "id" to "refs/heads/$base"
                ),
                "reviewers" to reviewers.map {
                    mapOf(
                        "user" to mapOf(
                            "name" to it,
                        )
                    )
                }
            ))
            .retrieve()
            .body(BitbucketServerPR::class.java)
            ?: throw BitbucketServerCannotCreatePRException()

    override fun approvePR(repo: BitbucketRepository, prId: Int, user: String, token: String) {
        tokenTemplate(token).put()
            .uri("/rest/api/latest/projects/${repo.project}/repos/${repo.repository}/pull-requests/${prId}/participants/${user}")
            .body(mapOf("status" to "APPROVED"))
            .retrieve()
            .toBodilessEntity()
    }

    override fun getPR(
        repo: BitbucketRepository,
        prId: Int
    ): BitbucketServerPR? =
        try {
            template.get().uri("/rest/api/latest/projects/${repo.project}/repos/${repo.repository}/pull-requests/${prId}").retrieve().body<BitbucketServerPR>()
        } catch (_: NotFound) {
            null
        }

    override fun isPRMergeable(repo: BitbucketRepository, prId: Int): Boolean {
        val response = template.get().uri("/rest/api/latest/projects/${repo.project}/repos/${repo.repository}/pull-requests/${prId}/merge").retrieve().body<PRMergeableResponse>()!!
        return response.outcome == "CLEAN"
                && response.vetoes.isNullOrEmpty()
                && !response.conflicted
    }

    override fun mergePR(repo: BitbucketRepository, prId: Int, message: String) {
        val pr = template.get().uri("/rest/api/latest/projects/${repo.project}/repos/${repo.repository}/pull-requests/${prId}").retrieve().body<PRResponse>()!!
        try {
            template.post()
                .uri("/rest/api/latest/projects/${repo.project}/repos/${repo.repository}/pull-requests/${prId}/merge")
                .body(
                    mapOf(
                        "message" to message,
                        "version" to pr.version,
                    )
                )
                .retrieve()
                .body(JsonNode::class.java)
        } catch (ex: Conflict) {
            throw BitbucketServerPRMergeRejectedException(prId, conflictReason(ex))
        }
    }

    /**
     * Reason given by Bitbucket Server for a `409`, from the messages of its error body.
     */
    private fun conflictReason(ex: Conflict): String =
        runCatching {
            ex.responseBodyAsString.parseAsJson()
                .path("errors").values()
                .map { error -> error.path("message").asText() }
                .filter { it.isNotBlank() }
                .joinToString("; ")
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: ex.statusText

    override fun getCommits(
        repo: BitbucketRepository,
        fromCommit: String,
        toCommit: String
    ): List<BitbucketServerCommit> =
        template.get().uri("/rest/api/latest/projects/${repo.project}/repos/${repo.repository}/commits?since=$fromCommit&until=$toCommit&limit=$maxCommits").retrieve().body<JsonNode>()!!.path("values").values().map {
            it.parse<BitbucketServerCommit>()
        }

    override fun getCommit(
        repository: BitbucketRepository,
        commit: String
    ): BitbucketServerCommit? =
        try {
            template.get().uri("/rest/api/latest/projects/${repository.project}/repos/${repository.repository}/commits/${commit}").retrieve().body<JsonNode>()!!.parse<BitbucketServerCommit>()
        } catch (_: NotFound) {
            null
        }

    override fun forEachCommit(repo: BitbucketRepository, code: (BitbucketServerCommit) -> Unit) {
        var start = 0
        var isLastPage = false
        while (!isLastPage) {
            val response = template.get().uri("/rest/api/latest/projects/${repo.project}/repos/${repo.repository}/commits?start=$start&limit=$maxCommits").retrieve().body<JsonNode>()!!
            response.path("values").forEach {
                code(it.parse<BitbucketServerCommit>())
            }
            isLastPage = response.path("isLastPage").asBoolean(true)
            if (!isLastPage) {
                start = response.path("nextPageStart").asInt()
            }
        }
    }

    private fun tokenTemplate(token: String) = restClientBuilder(baseUrl = configuration.url)
        .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer $token")
        .build()

    private class BranchInfoCommitResponse(
        val values: List<BranchInfoCommit>,
    )

    private class BranchInfoCommit(
        val displayId: String,
        val type: String,
    )

    private class PRResponse(
        val id: Int,
        val version: Int,
    )

    private class PendingPRsResponse(
        val values: List<PRResponse>,
    )

    private class PRMergeableResponse(
        val outcome: String,
        val vetoes: List<Veto>?,
        val conflicted: Boolean,
    )

    private class Veto(
        val summaryMessage: String,
    )

    private class CreateBranchResponse(
        val latestCommit: String,
    )

    private class ProjectsResponse(
        val values: List<BitbucketProject>
    )

    private class RepositoriesResponse(
        val values: List<RepositoriesResponseItem>
    )

    private class RepositoriesResponseItem(
        @Suppress("unused") val id: Int,
        val slug: String
    )

    private class FindBranchesResponse(
        val values: List<FindBranchesItem>,
    )

    private class FindBranchesItem(
        val displayId: String,
    )

    private class RepositoryLastModifiedResponse(
        val latestCommit: CommitResponse?
    )

    private class GetBranchLastCommitResponse(
        val values: List<CommitResponse>,
    )

    private class CommitResponse(
        val id: String,
        val authorTimestamp: Long?
    )

    private class BitbucketServerCannotCreateBranchException : BaseException("Cannot create branch in Bitbucket Server")
    private class BitbucketServerCannotCreatePRException : BaseException("Cannot create PR in Bitbucket Server")

}

private fun basicAuthTemplate(configuration: StashConfiguration): RestClient {
    val user = requireNotNull(configuration.user) { "Username must not be null" }
    val password = requireNotNull(configuration.password) { "Password must not be null" }
    return restClientBuilder(baseUrl = configuration.url)
        .defaultHeaders { it.setBasicAuth(user, password) }
        .build()
}
