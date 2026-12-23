package net.nemerosa.ontrack.extension.github.client

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import tools.jackson.databind.JsonNode
import io.micrometer.core.instrument.MeterRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import net.nemerosa.ontrack.common.BaseException
import net.nemerosa.ontrack.common.runIf
import net.nemerosa.ontrack.common.untilTimeout
import net.nemerosa.ontrack.extension.github.app.GitHubAppRateLimitMetricsNames
import net.nemerosa.ontrack.extension.github.app.GitHubAppTokenService
import net.nemerosa.ontrack.extension.github.model.*
import net.nemerosa.ontrack.extension.github.support.parseLocalDateTime
import net.nemerosa.ontrack.git.support.GitConnectionConfig
import net.nemerosa.ontrack.git.support.GitConnectionRetry
import net.nemerosa.ontrack.json.*
import net.nemerosa.ontrack.model.metrics.increment
import org.apache.commons.codec.binary.Base64
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import net.nemerosa.ontrack.extension.support.client.restClientBuilder
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.client.ClientHttpRequestInitializer
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClientResponseException
import org.springframework.web.client.RestClient
import org.springframework.web.client.body
import java.time.Duration
import java.time.LocalDateTime
import java.util.*

/**
 * GitHub client which uses the GitHub Rest API at https://docs.github.com/en/rest
 */
class DefaultOntrackGitHubClient(
    private val configuration: GitHubEngineConfiguration,
    private val gitHubAppTokenService: GitHubAppTokenService,
    private val timeout: Duration = Duration.ofSeconds(60),
    private val retries: UInt = 3u,
    private val interval: Duration = Duration.ofSeconds(30),
    private val gitConnectionConfig: GitConnectionConfig,
    private val notFoundRetries: UInt = 6u,
    private val notFoundInterval: Duration = Duration.ofSeconds(5),
    private val meterRegistry: MeterRegistry,
) : OntrackGitHubClient {

    private val logger: Logger = LoggerFactory.getLogger(OntrackGitHubClient::class.java)

    private val workflowLauncher = GitHubWorkflowLauncher()

    override fun getRateLimit(): GitHubRateLimit? =
        try {
            createGitHubRestClient()("Gets rate limit") {
                get().uri("/rate_limit").retrieve().body<JsonNode>()!!.getJsonField("resources")?.run {
                    parse()
                }
            }
        } catch (_: HttpClientErrorException.NotFound) {
            // Rate limit not supported
            null
        } catch (any: Exception) {
            logger.error(
                "Cannot get the rate limit for GitHub at ${configuration.url} (config = ${configuration.name})",
                any
            )
            // No rate limit
            null
        }

    override val organizations: List<GitHubUser>
        get() = if (configuration.authenticationType == GitHubAuthenticationType.APP) {
            listOfNotNull(
                gitHubAppTokenService.getAppInstallationAccount(configuration)?.run {
                    GitHubUser(
                        login = login,
                        url = url,
                    )
                }
            )
        } else {
            // Getting a client
            val client = createGitHubRestClient()
            // Gets the organization names
            client("Gets list of organizations") {
                get().uri("/user/orgs?per_page=100").retrieve().body<JsonNode>()!!.values().map { node ->
                    node.parse()
                }
            }
        }

    override fun findRepositoriesByOrganization(organization: String): List<GitHubRepository> =
        paginateGraphQL(
            message = "Getting repositories for organization $organization",
            query = """
                query OrgRepositories(${'$'}login: String!, ${'$'}after: String) {
                  organization(login: ${'$'}login) {
                    repositories(first: 100, after: ${'$'}after) {
                      pageInfo {
                        hasNextPage
                        endCursor
                      }
                      nodes {
                        name
                        description
                        updatedAt
                        createdAt
                      }
                    }
                  }
                }
            """,
            variables = mapOf("login" to organization),
            collectionAt = listOf("organization", "repositories"),
            nodes = true
        ) { node ->
            GitHubRepository(
                name = node.path("name").asText(),
                description = node.path("description").asText(),
                lastUpdate = node.path("updatedAt")?.asText()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { parseLocalDateTime(it) },
                createdAt = node.path("createdAt")?.asText()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { parseLocalDateTime(it) }
            )
        } ?: throw GitHubNoGraphQLResponseException("Getting repositories for organization $organization")

    private fun getRepositoryParts(repository: String): Pair<String, String> {
        val login = repository.substringBefore("/")
        val name = repository.substringAfter("/")
        return login to name
    }

    override fun getIssue(repository: String, id: Int): GitHubIssue? {
        // Logging
        logger.debug("[github] Getting issue {}/{}", repository, id)
        // Getting a client
        val client = createGitHubRestClient()
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)
        // Gets the issue
        return try {
            client("Get issue $repository#$id") {
                get().uri("/repos/$owner/$name/issues/$id").retrieve().body<JsonNode>()!!.let {
                    GitHubIssue(
                        id = id,
                        url = it.getRequiredTextField("html_url"),
                        summary = it.getRequiredTextField("title"),
                        body = it.getTextField("body") ?: "",
                        bodyHtml = it.getTextField("body") ?: "",
                        assignee = it.getUserField("assignee"),
                        labels = it.getLabels(),
                        state = it.getState(),
                        milestone = it.getMilestone(),
                        createdAt = it.getCreatedAt(),
                        updateTime = it.getUpdatedAt(),
                        closedAt = it.getClosedAt(),
                    )
                }
            }
        } catch (ex: GitHubErrorsException) {
            if (ex.status == 404) {
                null
            } else {
                throw ex
            }
        }
    }

    override fun getOrganizationTeams(login: String): List<GitHubTeam>? =
        paginateGraphQL(
            message = "Getting teams for $login organization",
            query = """
               query OrgTeams(${'$'}login: String!, ${'$'}after: String) {
                  organization(login: ${'$'}login) {
                    teams(first: 100, after: ${'$'}after) {
                      pageInfo {
                        hasNextPage
                        endCursor
                      }
                      nodes {
                        slug
                        name
                        description
                        url
                      }
                    }
                  }
                } 
            """,
            variables = mapOf(
                "login" to login
            ),
            collectionAt = listOf("organization", "teams"),
            nodes = true
        ) { teamNode ->
            GitHubTeam(
                slug = teamNode.path("slug").asText(),
                name = teamNode.path("name").asText(),
                description = teamNode.path("description").asText(),
                html_url = teamNode.path("url").asText()
            )
        }

    override fun getTeamRepositories(login: String, teamSlug: String): List<GitHubTeamRepository>? =
        paginateGraphQL(
            message = "Getting repositories for team $teamSlug in organization $login",
            query = """
                query TeamRepositories(${'$'}login: String!, ${'$'}team: String!, ${'$'}after: String) {
                  organization(login: ${'$'}login) {
                    team(slug: ${'$'}team) {
                      repositories(first: 100, after: ${'$'}after) {
                        pageInfo {
                          hasNextPage
                          endCursor
                        }
                        edges {
                          permission
                          node {
                            name
                          }
                        }
                      }
                    }
                  }
                }
            """,
            variables = mapOf(
                "login" to login,
                "team" to teamSlug
            ),
            collectionAt = listOf("organization", "team", "repositories"),
            nodes = false
        ) { edge ->
            GitHubTeamRepository(
                repository = edge.path("node").path("name").asText(),
                permission = edge.path("permission").asText().let { GitHubRepositoryPermission.valueOf(it) }
            )
        }

    private fun <T> paginateGraphQL(
        message: String,
        query: String,
        variables: Map<String, *> = emptyMap<String, Any>(),
        collectionAt: List<String>,
        nodes: Boolean = false,
        code: (node: JsonNode) -> T,
    ): List<T>? {
        val results = mutableListOf<T>()
        var hasNext = true
        var after: String? = null
        while (hasNext) {
            val actualVariables = variables + ("after" to after)
            try {
                graphQL(message, query, actualVariables) { data ->
                    var page = data
                    collectionAt.forEach { childName ->
                        page = page.path(childName)
                    }
                    // List of results
                    val list = if (nodes) {
                        page.path("nodes")
                    } else {
                        page.path("edges")
                    }
                    // Conversion
                    list.forEach { item ->
                        results += code(item)
                    }
                    // Pagination
                    val pageInfo = page.path("pageInfo")
                    hasNext = pageInfo.path("hasNextPage").asBoolean()
                    if (hasNext) {
                        after = pageInfo.path("endCursor").asText()
                    }
                }
            } catch (_: GitHubNoGraphQLResponseException) {
                return null
            }
        }
        return results
    }

    override fun <T> graphQL(
        message: String,
        query: String,
        variables: Map<String, *>,
        token: String?,
        code: (data: JsonNode) -> T,
    ): T {
        // Getting a client
        val client = createGitHubClient(graphql = true, token = token)
        // GraphQL call
        return client(message) {
            val response = post()
                .uri("/graphql")
                .body(
                    mapOf(
                        "query" to query,
                        "variables" to variables
                    )
                )
                .retrieve()
                .body<JsonNode>()
            if (response != null) {
                val errors = response.path("errors")
                if (errors != null && errors.isArray && errors.size() > 0) {
                    val messages: List<String> = errors.values().map { it.path("message").asText() }
                    throw GitHubNoGraphQLErrorsException(message, messages)
                } else {
                    val data = response.path("data")
                    code(data)
                }
            } else {
                throw GitHubNoGraphQLResponseException(message)
            }
        }
    }

    private operator fun <T> RestClient.invoke(
        message: String,
        code: RestClient.() -> T,
    ): T {
        logger.debug("[github] {}", message)
        return try {
            GitConnectionRetry.retry(
                message = message,
                defaultRetries = retries,
                defaultInterval = interval,
                config = gitConnectionConfig,
            ) {
                code()
            }
        } catch (ex: RestClientResponseException) {
            val error = ex.getJsonGitHubErrorMessage()
            if (error != null) {
                throw GitHubErrorsException(message, error, ex.statusCode.value())
            } else {
                throw ex
            }
        }
    }

    private fun RestClientResponseException.getJsonGitHubErrorMessage(): GitHubErrorMessage? {
        val contentType: Any? = this.responseHeaders?.contentType
        return if (contentType != null && contentType is MediaType && contentType.includes(MediaType.APPLICATION_JSON)) {
            val json = this.responseBodyAsString
            try {
                json.parseAsJson().parseOrNull<GitHubErrorMessage>()
            } catch (_: JsonParseException) {
                null
            }
        } else {
            null
        }
    }

    override fun createGitHubRestClient(token: String?): RestClient =
        createGitHubClient(graphql = false, token = token)

    private fun createGitHubClient(graphql: Boolean, token: String?): RestClient =
        createGitHubClientBuilder(graphql, token).build()

    /**
     * Configured builder of the client, before it is built — so that a test can bind a mock server to it.
     */
    internal fun createGitHubClientBuilder(graphql: Boolean, token: String?): RestClient.Builder = restClientBuilder(
        baseUrl = getApiRoot(configuration.url, graphql),
        settings = HttpClientSettings.defaults().withTimeouts(timeout, timeout),
    ).also { builder ->
        // Not `apply`: `RestClient.Builder.apply(Consumer)` would win over it
        with(builder) {
            if (token != null) {
                defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer $token")
            } else {
                when (configuration.authenticationType) {
                    GitHubAuthenticationType.ANONYMOUS -> {} // Nothing to be done
                    GitHubAuthenticationType.PASSWORD -> {
                        val user = requireNotNull(configuration.user) { "Username must not be null" }
                        val password = requireNotNull(configuration.password) { "Password must not be null" }
                        defaultHeaders { it.setBasicAuth(user, password) }
                    }

                    GitHubAuthenticationType.USER_TOKEN -> {
                        val user = requireNotNull(configuration.user) { "Username must not be null" }
                        val password = requireNotNull(configuration.oauth2Token) { "Password must not be null" }
                        defaultHeaders { it.setBasicAuth(user, password) }
                    }

                    GitHubAuthenticationType.TOKEN -> {
                        defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer ${configuration.oauth2Token}")
                    }

                    // The installation token is read on every request, not once: a client may outlive
                    // the token (e.g. the lookup of a workflow run) and the token cache renews it hourly
                    GitHubAuthenticationType.APP -> {
                        requestInitializer(ClientHttpRequestInitializer { request ->
                            request.headers.set(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer ${gitHubAppTokenService.getAppInstallationToken(configuration)}"
                            )
                        })
                    }
                }
            }
        }
    }

    override fun getPR(
        repository: String,
        pr: Int
    ): GitHubPR? {
        // Getting a client
        val client = createGitHubRestClient()
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)
        // Getting the PR
        return try {
            client("Get PR $repository#$pr") {
                get().uri("/repos/$owner/$name/pulls/$pr").retrieve().body<GitHubPR>()
            }
        } catch (ex: GitHubErrorsException) {
            if (ex.status == 404) {
                null
            } else {
                throw ex
            }
        }
    }

    override fun getRepositorySettings(repository: String, askVisibility: Boolean): GitHubRepositorySettings {
        val (login, name) = getRepositoryParts(repository)
        return graphQL(
            message = "Get description for $repository",
            query = """
                query Description(${'$'}login: String!, ${'$'}name: String!) {
                  organization(login: ${'$'}login) {
                    repository(name: ${'$'}name) {
                        description
                        defaultBranchRef {
                            name
                        }
                        hasWikiEnabled
                        hasIssuesEnabled
                        hasProjectsEnabled
                    }
                  }
                }
            """,
            variables = mapOf("login" to login, "name" to name)
        ) { data ->
            val repo = data.path("organization").path("repository")
            val description = repo.path("description")
                .asText()
                ?.takeIf { it.isNotBlank() }
            val branch = repo.path("defaultBranchRef")
                .path("name")
                .asText()
                ?.takeIf { it.isNotBlank() }
            val hasWikiEnabled = repo.getBooleanField("hasWikiEnabled") ?: false
            val hasIssuesEnabled = repo.getBooleanField("hasIssuesEnabled") ?: false
            val hasProjectsEnabled = repo.getBooleanField("hasProjectsEnabled") ?: false
            // Visibility
            var visibility: GitHubRepositoryVisibility? = null
            if (askVisibility) {
                // Unfortunately, as of now, the visibility flag is not available through the GraphQL API
                // and a REST call is therefore needed to get this information
                val rest = createGitHubRestClient()
                visibility = rest.get().uri("/repos/${login}/${name}").retrieve().body<GitHubRepositoryWithVisibility>()
                    ?.visibility
                    ?.uppercase()
                    ?.let { GitHubRepositoryVisibility.valueOf(it) }
            }
            // OK
            GitHubRepositorySettings(
                description = description,
                defaultBranch = branch,
                hasWikiEnabled = hasWikiEnabled,
                hasIssuesEnabled = hasIssuesEnabled,
                hasProjectsEnabled = hasProjectsEnabled,
                visibility = visibility,
            )
        }
    }

    override fun getFileContent(
        repository: String,
        branch: String?,
        path: String,
        retryOnNotFound: Boolean,
    ): ByteArray? =
        getFile(repository, branch, path, retryOnNotFound)?.contentAsBinary()

    override fun getFile(repository: String, branch: String?, path: String, retryOnNotFound: Boolean): GitHubFile? {

        // Logging
        logger.debug("[github] Getting file {}/{}@{} with retryOnNotFound=$retryOnNotFound", repository, path, branch)
        // Getting a client
        val client = createGitHubRestClient()
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)

        fun internalDownload(): GitHubFile? {
            return try {
                val restPath = "/repos/$owner/$name/contents/$path".runIf(branch != null) {
                    "$this?ref=$branch"
                }
                client("Get file content $repository/$path@$branch") {
                    get().uri(restPath).retrieve().body<GitHubGetContentResponse>()!!.let {
                        GitHubFile(
                            content = it.content,
                            sha = it.sha,
                        )
                    }
                }
            } catch (ex: GitHubErrorsException) {
                if (ex.status == 404) {
                    null
                } else {
                    throw ex
                }
            }
        }

        return if (retryOnNotFound) {
            var file: GitHubFile? = null
            var tries = 0u
            runBlocking {
                while (file == null && tries < notFoundRetries) {
                    tries++
                    logger.debug(
                        "[github] Getting file {}/{}@{} with tries $tries/$notFoundRetries",
                        repository,
                        path,
                        branch
                    )
                    file = internalDownload()
                    if (file == null) {
                        // Waiting before the next retry
                        delay(notFoundInterval.toMillis())
                    }
                }
            }
            file
        } else {
            internalDownload()
        }
    }

    private fun <T> retryOnNotFound(
        message: String,
        call: RestClient.() -> T?,
    ): T? {
        val client = createGitHubRestClient()

        fun internalCall(): T? {
            return try {
                client(message) {
                    call()
                }
            } catch (ex: GitHubErrorsException) {
                if (ex.status == 404) {
                    null
                } else {
                    throw ex
                }
            }
        }

        var result: T? = null
        var tries = 0u
        runBlocking {
            while (result == null && tries < retries) {
                tries++
                logger.debug("$message - tries $tries/$retries")
                result = internalCall()
                if (result == null) {
                    // Waiting before the next retry
                    delay(interval.toMillis())
                }
            }
        }

        return result
    }

    override fun getBranchLastCommit(repository: String, branch: String, retryOnNotFound: Boolean): String? {
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)
        // Retries
        if (retryOnNotFound) {
            return retryOnNotFound("Get last commit for $branch") {
                get()
                    .uri("/repos/${owner}/${name}/git/ref/heads/${branch}")
                    .retrieve()
                    .body<GitHubGetRefResponse>()
                    ?.`object`?.sha
            }
        } else {
            val client = createGitHubRestClient()
            return try {
                client.get()
                    .uri("/repos/${owner}/${name}/git/ref/heads/${branch}")
                    .retrieve()
                    .body<GitHubGetRefResponse>()
                    ?.`object`?.sha
            } catch (_: HttpClientErrorException.NotFound) {
                null
            }
        }
    }

    override fun deleteBranch(repository: String, branch: String) {
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)
        retryOnNotFound("Delete branch $branch") {
            delete()
                .uri("/repos/${owner}/${name}/git/refs/heads/${branch}")
                .retrieve()
                .toBodilessEntity()
        }
    }

    override fun createBranch(repository: String, source: String, destination: String): String? {
        // Gets the last commit of the source branch
        val sourceCommit = getBranchLastCommit(repository, source) ?: return null
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)
        // Retries
        return retryOnNotFound("Create branch $destination from $source (source commit = $sourceCommit)") {
            post()
                .uri("/repos/${owner}/${name}/git/refs")
                .body(
                    mapOf(
                        "ref" to "refs/heads/$destination",
                        "sha" to sourceCommit
                    )
                )
                .retrieve()
                .body<GitHubGetRefResponse>()
        }?.`object`?.sha
    }

    override fun setFileContent(
        repository: String,
        branch: String,
        sha: String,
        path: String,
        content: ByteArray,
        message: String
    ) {
        // Getting a client
        val client = createGitHubRestClient()
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)
        // Call
        client("Setting file content at $path for branch $branch") {
            put()
                .uri("/repos/$owner/$name/contents/$path")
                .body(
                    mapOf(
                        "message" to message,
                        "content" to Base64.encodeBase64String(content),
                        "sha" to sha,
                        "branch" to branch
                    )
                )
                .retrieve()
                .toBodilessEntity()
        }
    }

    override fun createPR(
        repository: String,
        title: String,
        head: String,
        base: String,
        body: String,
        reviewers: List<String>,
    ): GitHubPR {
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)
        // Retries
        return retryOnNotFound("Creating PR from $head to $base") {
            val pr = post()
                .uri("/repos/$owner/$name/pulls")
                .body(
                    mapOf(
                        "title" to title,
                        "head" to head,
                        "base" to base,
                        "body" to body
                    )
                )
                .retrieve()
                .body<GitHubPullRequestResponse>()
            // Requesting reviewers
            if (pr != null && reviewers.isNotEmpty()) {
                post()
                    .uri("/repos/$owner/$name/pulls/${pr.number}/requested_reviewers")
                    .body(
                        mapOf(
                            "reviewers" to reviewers,
                        )
                    )
                    .retrieve()
                    .body<JsonNode>()
            }
            // OK
            pr
        }?.run {
            // OK
            GitHubPR(
                number = number,
                mergeable = mergeable,
                mergeable_state = mergeable_state,
                html_url = html_url,
                state = state,
                merged = merged,
            )
        } ?: throw IllegalStateException("PR creation response did not return a PR.")
    }

    override fun approvePR(repository: String, pr: Int, body: String, token: String?) {
        // Getting a client
        val client = createGitHubRestClient(token)
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)
        // Call
        client("Approving PR $pr") {
            post()
                .uri("/repos/$owner/$name/pulls/$pr/reviews")
                .body(
                    mapOf(
                        "body" to body,
                        "event" to "APPROVE"
                    )
                )
                .retrieve()
                .body<JsonNode>()
        }
    }

    override fun enableAutoMerge(repository: String, pr: Int, message: String) {
        // Getting a client
        val client = createGitHubRestClient()
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)
        // Gets the GraphQL node ID for this PR
        val nodeId = client("Getting PR node ID") {
            get()
                .uri("/repos/${owner}/${name}/pulls/${pr}")
                .retrieve()
                .body<GitHubPullRequestResponse>()
        }?.node_id ?: error("Cannot get PR node ID")
        // Only the GraphQL API is available
        graphQL(
            "Enabling auto merge on PR $pr",
            """
                 mutation EnableAutoMerge(${'$'}prNodeId: ID!, ${'$'}commitHeadline: String!) {
                    enablePullRequestAutoMerge(input: {
                        pullRequestId: ${'$'}prNodeId,
                        commitHeadline: ${'$'}commitHeadline
                    }) {
                        pullRequest {
                            number
                        }
                    }
                 }
            """,
            mapOf(
                "prNodeId" to nodeId,
                "commitHeadline" to message,
            )
        ) { data ->
            val prNumber = data.path("enablePullRequestAutoMerge").path("pullRequest").path("number")
            if (prNumber.isNullOrNullNode()) {
                throw GitHubAutoMergeNotEnabledException(repository)
            }
        }
    }

    override fun isPRMergeable(repository: String, pr: Int): Boolean {
        // Getting a client
        val client = createGitHubRestClient()
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)
        // Call
        return client("Checking if PR $pr is mergeable") {
            val response = get()
                .uri("/repos/$owner/$name/pulls/$pr")
                .retrieve()
                .body<GitHubPullRequestResponse>()
            // We need both the mergeable flag and the mergeable state
            // Mergeable is not enough since it represents only the fact that the branch can be merged
            // from a Git-point of view and does not represent the checks
            (response?.mergeable ?: false) && (response.mergeable_state == "clean")
        }
    }

    override fun mergePR(repository: String, pr: Int, message: String) {
        // Getting a client
        val client = createGitHubRestClient()
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)
        // Call
        client("Merging PR $pr") {
            put()
                .uri("/repos/$owner/$name/pulls/$pr/merge")
                .body(
                    mapOf(
                        "commit_title" to message,
                    )
                )
                .retrieve()
                .toBodilessEntity()
        }
    }

    override fun mergeBranch(repository: String, head: String, base: String): GitHubCommit? {
        val client = createGitHubRestClient()
        val (owner, name) = getRepositoryParts(repository)
        return client.post()
            .uri("/repos/$owner/$name/merges")
            .body(
                mapOf(
                    "base" to base,
                    "head" to head,
                )
            )
            .retrieve()
            .body<GitHubCommit>()
    }

    override fun compareCommits(repository: String, base: String, head: String): List<GitHubCommit> {
        // Getting a client
        val client = createGitHubRestClient()
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)
        // Call
        return client<List<GitHubCommit>>("Comparing commits") {
            get().uri(
                "/repos/$owner/$name/compare/$base...$head"
            ).retrieve().body<JsonNode>()!!.path("commits").values().map { commitNode ->
                commitNode.parse()
            }
        }.reversed()
    }

    /**
     * Compares the branch (base) with the commit (head): the branch contains the commit when the
     * commit is behind it or identical to its head. In both cases, the commit has nothing the branch
     * has not, so the answer carries no commit and no file.
     */
    override fun isCommitInBranch(repository: String, commit: String, branch: String): Boolean {
        // Getting a client
        val client = createGitHubRestClient()
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)
        // Call
        return try {
            val status = client("Checking if commit $commit is in branch $branch") {
                get().uri(
                    "/repos/$owner/$name/compare/$branch...$commit?per_page=1"
                ).retrieve().body<JsonNode>()
            }?.path("status")?.asText()
            status == "behind" || status == "identical"
        } catch (ex: GitHubErrorsException) {
            if (ex.status == 404) {
                false
            } else {
                throw ex
            }
        } catch (_: HttpClientErrorException.NotFound) {
            false
        }
    }

    override fun getCommit(
        repository: String,
        commit: String
    ): GitHubCommit? {
        // Getting a client
        val client = createGitHubRestClient()
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)
        // Call
        return try {
            client("Getting commit $commit") {
                get().uri(
                    "/repos/$owner/$name/commits/$commit"
                ).retrieve().body<GitHubCommit>()
            }
        } catch (ex: GitHubErrorsException) {
            if (ex.status == 404) {
                null
            } else {
                throw ex
            }
        } catch (_: HttpClientErrorException.NotFound) {
            null
        }
    }

    override fun launchWorkflowRun(
        repository: String,
        workflow: String,
        branch: String,
        inputs: Map<String, String>,
        sendId: Boolean,
        retries: Int,
        retriesDelaySeconds: Int,
    ): Long {
        // Getting a client
        val client = createGitHubRestClient()
        // Dispatching & looking for the launched workflow run
        return workflowLauncher.launch(
            client = client,
            repository = repository,
            workflow = workflow,
            branch = branch,
            inputs = inputs,
            sendId = sendId,
            retries = retries,
            retriesDelaySeconds = retriesDelaySeconds,
        )
    }

    override fun dispatchWorkflowRun(
        repository: String,
        workflow: String,
        branch: String,
        inputs: Map<String, String>,
        sendId: Boolean,
    ): GitHubWorkflowDispatch = workflowLauncher.dispatch(
        client = createGitHubRestClient(),
        repository = repository,
        workflow = workflow,
        branch = branch,
        inputs = inputs,
        sendId = sendId,
    )

    override fun findWorkflowRun(repository: String, workflow: String, branch: String, id: String): Long? =
        workflowLauncher.find(
            client = createGitHubRestClient(),
            repository = repository,
            workflow = workflow,
            branch = branch,
            id = id,
        )

    override fun getWorkflowRun(repository: String, runId: Long): WorkflowRun {
        val client = createGitHubRestClient()
        return client.get().uri("/repos/$repository/actions/runs/$runId").retrieve().body<WorkflowRun>()!!
    }

    override fun waitUntilWorkflowRun(repository: String, runId: Long, retries: Int, retriesDelaySeconds: Int) {
        val success = runBlocking {
            untilTimeout(
                name = "Waiting for workflow run $repository/$runId",
                retryCount = retries,
                retryDelay = Duration.ofSeconds(retriesDelaySeconds.toLong()),
            ) {
                val run = getWorkflowRun(repository, runId)
                run.success
            }
        }
        if (!success) {
            throw GitHubWorkflowRunFailedException(repository, runId)
        }
    }

    override fun getIssueLastCommit(repository: String, key: Int): String? {
        // Getting a client
        val client = createGitHubRestClient()
        // Gets the repository for this project
        val (owner, name) = getRepositoryParts(repository)
        // Search commits mentioning the issue, sorted by most recent
        return try {
            val url = "/search/commits?q={query}&sort={sort}&order={order}"
            val params = mapOf(
                "query" to "repo:$owner/$name #$key",
                "sort" to "committer-date",
                "order" to "desc"
            )
            val node = client.get().uri(url, params).retrieve().body<JsonNode>()!!
            val items = node.path("items")
            if (items.isArray && items.size() > 0) {
                items[0].path("sha").asText(null)
            } else {
                null
            }
        } catch (_: HttpClientErrorException.NotFound) {
            null
        } catch (ex: HttpClientErrorException.Forbidden) {
            val error = ex.getJsonGitHubErrorMessage()
            if (error != null && "rate limit exceeded" in error.message) {
                // The search API has very restrictive API rate limits
                meterRegistry.increment(
                    GitHubAppRateLimitMetricsNames.Search.ontrack_extension_github_ratelimit_search_exceeded,
                    "repository" to repository
                )
                null
            } else {
                throw ex
            }
        }
    }

    override fun forAllCommits(repository: String, code: (commit: GitHubCommit) -> Unit) {
        val (owner, name) = getRepositoryParts(repository)
        paginateGraphQL(
            message = "Iterating over all commits for $repository",
            query = $$"""
                query AllCommits($owner: String!, $name: String!, $after: String) {
                    repository(owner: $owner, name: $name) {
                        defaultBranchRef {
                            target {
                                ... on Commit {
                                    history(first: 100, after: $after) {
                                        pageInfo {
                                            hasNextPage
                                            endCursor
                                        }
                                        edges {
                                            node {
                                                oid
                                                url
                                                message
                                                author {
                                                    name
                                                    email
                                                    date
                                                }
                                                committer {
                                                    name
                                                    email
                                                    date
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            """,
            variables = mapOf(
                "owner" to owner,
                "name" to name
            ),
            collectionAt = listOf("repository", "defaultBranchRef", "target", "history"),
            nodes = false,
        ) { n ->
            val node = n.path("node")
            val sha = node.path("oid").asText()
            val url = node.path("url").asText()
            val message = node.path("message").asText()
            val author = node.path("author").toGitHubAuthor()
            val committer = node.path("committer").toGitHubAuthor()
            code(
                GitHubCommit(
                    sha = sha,
                    url = url,
                    commit = GitHubCommitInfo(
                        author = author,
                        committer = committer,
                        message = message
                    ),
                    parents = null // Not needed for now
                )
            )
        }
    }

    private fun JsonNode.toGitHubAuthor() = GitHubAuthor(
        name = path("name").asText(),
        email = path("email").asText(),
        date = path("date").asText().let { parseLocalDateTime(it) }
    )

    private fun JsonNode.getUserField(field: String): GitHubUser? =
        getJsonField(field)?.run {
            GitHubUser(
                login = getRequiredTextField("login"),
                url = getTextField("html_url"),
            )
        }

    private fun JsonNode.getLabels(): List<GitHubLabel> {
        val field = "labels"
        return if (has(field)) {
            val list = get(field)
            list.values().map { node ->
                GitHubLabel(
                    name = node.getRequiredTextField("name"),
                    color = node.getRequiredTextField("color"),
                )
            }
        } else {
            emptyList()
        }
    }

    private fun JsonNode.getState(): GitHubState {
        val value = getRequiredTextField("state")
        return GitHubState.valueOf(value)
    }

    private fun JsonNode.getMilestone(): GitHubMilestone? = getJsonField("milestone")?.let { node ->
        GitHubMilestone(
            title = node.getRequiredTextField("title"),
            state = node.getState(),
            number = node.getRequiredIntField("number"),
            url = node.getRequiredTextField("html_url"),
        )
    }

    private fun JsonNode.getCreatedAt(): LocalDateTime =
        getRequiredDateTime("created_at")

    private fun JsonNode.getUpdatedAt(): LocalDateTime =
        getRequiredDateTime("updated_at")

    private fun JsonNode.getClosedAt(): LocalDateTime? =
        getDateTime("closed_at")

    private fun JsonNode.getRequiredDateTime(field: String): LocalDateTime =
        getDateTime(field) ?: throw JsonParseException("Missing field $field")

    private fun JsonNode.getDateTime(field: String): LocalDateTime? =
        getTextField(field)?.let {
            parseLocalDateTime(it)
        }

    companion object {
        /**
         * Cloud root API
         */
        private const val CLOUD_ROOT_API = "https://api.github.com"

        /**
         * Gets the API URL for the given server URL, for REST or for GraphQL.
         *
         * If [graphql] is true, the URL is returned _without_ the `/graphql` suffix.
         */
        fun getApiRoot(url: String, graphql: Boolean): String =
            // Cloud version
            if (url.trimEnd('/') == "https://github.com") {
                CLOUD_ROOT_API
            }
            // Enterprise version
            else {
                val rootUrl = url.trimEnd('/')
                if (graphql) {
                    "$rootUrl/api"
                } else {
                    "$rootUrl/api/v3"
                }
            }
    }

    private class GitHubNoGraphQLResponseException(message: String) : BaseException(
        """
            $message
            
            No GraphQL response was returned.
        """.trimIndent()
    )

    private class GitHubNoGraphQLErrorsException(message: String, messages: List<String>) : BaseException(
        format(message, messages)
    ) {
        companion object {
            fun format(message: String, messages: List<String>): String {
                val list = messages.joinToString("\n") { " - $it" }
                return "$message\n\n$list"
            }
        }
    }

    private class GitHubErrorsException(
        message: String,
        error: GitHubErrorMessage,
        val status: Int,
    ) : BaseException("HTTP $status: ${error.format(message)}")

    @JsonIgnoreProperties(ignoreUnknown = true)
    private data class GitHubErrorMessage(
        val message: String,
        val errors: List<GitHubError>?,
    ) {
        fun format(message: String): String = mapOf(
            "message" to message,
            "exception" to this
        ).toString()
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private data class GitHubError(
        val resource: String,
        val field: String,
        val code: String,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    private data class GitHubGetRefResponse(
        val `object`: GitHubObject,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    private data class GitHubObject(
        val sha: String,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    private data class GitHubGetContentResponse(
        /**
         * Base64 encoded content
         */
        val content: String,
        /**
         * SHA of the file
         */
        val sha: String,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    private data class GitHubPullRequestResponse(
        /**
         * Local ID of the PR
         */
        val number: Int,
        /**
         * Node ID (for use in GraphQL)
         */
        val node_id: String,
        /**
         * Is the PR mergeable?
         */
        val mergeable: Boolean?,
        /**
         * Mergeable status
         */
        val mergeable_state: String?,
        /**
         * Link to the PR
         */
        val html_url: String?,
        /**
         * Merged status
         */
        val merged: Boolean,
        /**
         * State
         */
        val state: String,
    )

}