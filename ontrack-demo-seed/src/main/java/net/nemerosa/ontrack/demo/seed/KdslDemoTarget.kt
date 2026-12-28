package net.nemerosa.ontrack.demo.seed

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.kdsl.connector.Connector
import net.nemerosa.ontrack.kdsl.spec.settings.SettingsInterface
import net.nemerosa.ontrack.json.getTextField
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.AuditTrailStorageState
import net.nemerosa.ontrack.kdsl.connector.support.DefaultConnector
import net.nemerosa.ontrack.kdsl.spec.ValidationRun
import net.nemerosa.ontrack.kdsl.spec.changeStatus
import net.nemerosa.ontrack.kdsl.spec.shareBuildFilter
import net.nemerosa.ontrack.kdsl.spec.configurations.configurations
import net.nemerosa.ontrack.kdsl.spec.delete
import net.nemerosa.ontrack.kdsl.spec.extension.audittrail.EvidenceFile
import net.nemerosa.ontrack.kdsl.spec.extension.audittrail.attachEvidence
import net.nemerosa.ontrack.kdsl.spec.extension.audittrail.auditTrailStorageState
import net.nemerosa.ontrack.kdsl.spec.extension.audittrail.evidence
import net.nemerosa.ontrack.kdsl.spec.extension.audittrail.trail
import net.nemerosa.ontrack.kdsl.spec.admin.AccountGroup
import net.nemerosa.ontrack.kdsl.spec.admin.Agent
import net.nemerosa.ontrack.kdsl.spec.admin.admin
import net.nemerosa.ontrack.kdsl.spec.admin.agents
import net.nemerosa.ontrack.kdsl.spec.extension.agents.assistedBuildsRequire
import net.nemerosa.ontrack.kdsl.spec.extension.agents.nonAgentEvidence
import net.nemerosa.ontrack.kdsl.spec.extension.scm.assistedChange
import net.nemerosa.ontrack.kdsl.spec.withToken
import net.nemerosa.ontrack.kdsl.spec.extension.mcp.MCPOAuthAuthorization
import net.nemerosa.ontrack.kdsl.spec.extension.mcp.MCPOAuthPKCE
import net.nemerosa.ontrack.kdsl.spec.extension.mcp.mcpOAuth
import net.nemerosa.ontrack.kdsl.spec.extension.mcp.mcpOAuthServer
import net.nemerosa.ontrack.kdsl.spec.generateToken
import net.nemerosa.ontrack.kdsl.spec.globalMessages
import net.nemerosa.ontrack.kdsl.spec.revokeToken
import net.nemerosa.ontrack.kdsl.spec.Branch
import net.nemerosa.ontrack.kdsl.spec.Build
import net.nemerosa.ontrack.kdsl.spec.Label
import net.nemerosa.ontrack.kdsl.spec.Ontrack
import net.nemerosa.ontrack.kdsl.spec.Project
import net.nemerosa.ontrack.kdsl.spec.PromotionLevel
import net.nemerosa.ontrack.kdsl.spec.ValidationStamp
import net.nemerosa.ontrack.kdsl.spec.createLabel
import net.nemerosa.ontrack.kdsl.spec.deleteLabel
import net.nemerosa.ontrack.kdsl.spec.labels
import net.nemerosa.ontrack.kdsl.spec.setLabels
import net.nemerosa.ontrack.kdsl.spec.dashboards.DashboardWidget
import net.nemerosa.ontrack.kdsl.spec.dashboards.DashboardWidgetLayout
import net.nemerosa.ontrack.kdsl.connector.graphql.GraphQLClientException
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.WidgetDefinitionState
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.WidgetDefinitionVariableType
import net.nemerosa.ontrack.kdsl.spec.dashboards.WidgetDefinitionContent
import net.nemerosa.ontrack.kdsl.spec.dashboards.WidgetDefinitionVariable
import net.nemerosa.ontrack.kdsl.spec.dashboards.WidgetDefinitionVariableTargets
import net.nemerosa.ontrack.kdsl.spec.dashboards.applyDashboards
import net.nemerosa.ontrack.kdsl.spec.dashboards.dashboards
import net.nemerosa.ontrack.kdsl.spec.dashboards.deleteWidgetDefinition
import net.nemerosa.ontrack.kdsl.spec.dashboards.validateWidgetDefinition
import net.nemerosa.ontrack.kdsl.spec.dashboards.widgetDefinitions
import net.nemerosa.ontrack.kdsl.spec.dashboards.deleteDashboard
import net.nemerosa.ontrack.kdsl.spec.dashboards.saveDashboard
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.DashboardContextUserScope
import net.nemerosa.ontrack.kdsl.spec.extension.environments.Environment
import net.nemerosa.ontrack.kdsl.spec.extension.environments.Slot
import net.nemerosa.ontrack.kdsl.spec.extension.environments.environments
import net.nemerosa.ontrack.kdsl.spec.extension.environments.workflows.addWorkflow
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.SlotPipelineStatus
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.FindingKind
import net.nemerosa.ontrack.kdsl.spec.extension.findings.FindingsReportFormat
import net.nemerosa.ontrack.kdsl.spec.extension.findings.createFindingsValidationStamp
import net.nemerosa.ontrack.kdsl.spec.extension.findings.validateWithFindings
import net.nemerosa.ontrack.kdsl.spec.extension.general.AutoPromotionProperty
import net.nemerosa.ontrack.kdsl.spec.extension.general.ValidationScheduleProperty
import net.nemerosa.ontrack.kdsl.spec.extension.general.validationSchedule
import net.nemerosa.ontrack.kdsl.spec.extension.general.ValidationTimeoutProperty
import net.nemerosa.ontrack.kdsl.spec.extension.general.validationTimeout
import net.nemerosa.ontrack.kdsl.spec.extension.general.TestSummary
import net.nemerosa.ontrack.kdsl.spec.extension.general.createOnPromotionValidationStamp
import net.nemerosa.ontrack.kdsl.spec.extension.general.createTestSummaryValidationStamp
import net.nemerosa.ontrack.kdsl.spec.extension.general.validateWithTestSummary
import net.nemerosa.ontrack.kdsl.spec.extension.general.autoPromotion
import net.nemerosa.ontrack.kdsl.spec.extension.general.previousPromotionCondition
import net.nemerosa.ontrack.kdsl.spec.extension.general.promotionDependencies
import net.nemerosa.ontrack.kdsl.spec.extension.license.isLicensedFeatureEnabled
import net.nemerosa.ontrack.kdsl.spec.extension.notifications.NotificationsMgt
import net.nemerosa.ontrack.kdsl.spec.extension.notifications.http.HttpAuthentication
import net.nemerosa.ontrack.kdsl.spec.extension.notifications.http.HttpConfiguration
import net.nemerosa.ontrack.kdsl.spec.extension.notifications.http.HttpNotificationChannelConfig
import net.nemerosa.ontrack.kdsl.spec.extension.notifications.http.http
import net.nemerosa.ontrack.kdsl.spec.extension.notifications.notifications
import net.nemerosa.ontrack.kdsl.spec.extension.workflows.WorkflowInstanceNodeStatus
import net.nemerosa.ontrack.kdsl.spec.extension.workflows.WorkflowInstanceStatus
import net.nemerosa.ontrack.kdsl.spec.extension.workflows.workflows
import net.nemerosa.ontrack.kdsl.spec.extension.scm.MockScmRepositoryContext
import net.nemerosa.ontrack.kdsl.spec.extension.scm.mockScmBranchProperty
import net.nemerosa.ontrack.kdsl.spec.extension.scm.mockScmBuildCommitProperty
import net.nemerosa.ontrack.kdsl.spec.extension.scm.mockScmProjectProperty
import net.nemerosa.ontrack.kdsl.spec.extension.scorecard.Estate
import net.nemerosa.ontrack.kdsl.spec.extension.scorecard.EstateMarker
import net.nemerosa.ontrack.kdsl.spec.extension.scorecard.EstateReadingConfig
import net.nemerosa.ontrack.kdsl.spec.extension.scorecard.EstateSecurity
import net.nemerosa.ontrack.kdsl.spec.extension.scorecard.estates
import net.nemerosa.ontrack.kdsl.spec.extension.scorecard.recomputeScorecardAndWait
import net.nemerosa.ontrack.kdsl.spec.setProperty
import net.nemerosa.ontrack.yaml.Yaml
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import java.security.MessageDigest
import java.time.Duration
import java.time.LocalDateTime
import java.util.HexFormat
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.ProjectEntityType as GraphQLProjectEntityType

/**
 * [DemoTarget] against a real Yontrack instance, through the KDSL.
 *
 * Thin on purpose: every decision about what the demo contains lives in [DemoContent] and
 * [DemoSeed], so that both can be tested without a server.
 */
class KdslDemoTarget(private val ontrack: Ontrack) : DemoTarget {

    override fun projects(): List<DemoProject> = ontrack.projects().map { KdslDemoProject(ontrack, it) }

    /**
     * Asks the instance for its enabled node executors and notification channels rather than saving a
     * probe workflow: a saved workflow would outlive the reset.
     */
    override fun checkWorkflowsAvailable(executorIds: Set<String>, notificationChannels: Set<String>) {
        val (executors, channels) = try {
            ontrack.workflows.enabledNodeExecutors to ontrack.notifications.enabledChannels
        } catch (ex: Exception) {
            error(
                "The dataset has workflows, and the node executors and notification channels of this " +
                        "instance could not be read to check it runs them. Nothing was deleted." +
                        "\n\nThe server said:\n${ex.message}"
            )
        }
        val missing = (executorIds - executors).map { "the workflow node executor \"$it\"" } +
                (notificationChannels - channels).map { "the notification channel \"$it\"" }
        check(missing.isEmpty()) {
            "The dataset has workflows needing ${missing.joinToString(" and ")}, which this instance " +
                    "does not run. Check that `ontrack.config.extension.workflows.mock.enabled` " +
                    "(\"mock\") and `ontrack.config.extension.jenkins.mock.enabled` (\"mock-jenkins\") " +
                    "are set, and that the licence enables the environments (\"slot-pipeline-*\"). " +
                    "Nothing was deleted."
        }
    }

    /**
     * Asks the instance where its backend reaches its mock deployment API: the query exists only where
     * the mock deployment API is enabled, as the mock SCM mutations do, and it is the only one who
     * knows - see [HttpConfigurationSpec].
     */
    override fun checkHttpMockAvailable(): String =
        try {
            ontrack.notifications.http.mock.url
        } catch (ex: Exception) {
            error(
                "The dataset calls the mock deployment API of the instance, and this instance does not " +
                        "tell where it is. Check that `ontrack.config.extension.notifications.http.mock.enabled` " +
                        "(`ONTRACK_CONFIG_EXTENSION_NOTIFICATIONS_HTTP_MOCK_ENABLED`) is set. Nothing was deleted." +
                        "\n\nThe server said:\n${ex.message}"
            )
        }

    override fun saveHttpConfiguration(name: String, url: String) {
        val configurations = ontrack.configurations.http
        if (configurations.findByName(name) != null) {
            configurations.delete(name)
        }
        configurations.create(HttpConfiguration(name = name, url = url, authentication = HttpAuthentication.none()))
    }

    override fun accountGroup(spec: AccountGroupSpec): DemoAccountGroup =
        KdslDemoAccountGroup(
            ontrack.admin.findAccountGroupByName(spec.name)
                ?: ontrack.admin.createAccountGroup(spec.name, spec.description)
        )

    override fun unavailable(capability: DemoCapability): String? =
        when (capability) {
            DemoCapability.AUDIT_TRAIL -> auditTrailLicence
            DemoCapability.EVIDENCE -> auditTrailLicence ?: evidenceStorage() ?: auditTrailRest
            DemoCapability.TRAIL_TAMPERING -> tamperingSwitch() ?: auditTrailRest
            DemoCapability.MCP_SERVER -> mcpServer()
            DemoCapability.MCP_OAUTH -> mcpServer() ?: mcpOAuth()
        }

    /**
     * Asked of the metadata of the authorization server, which names its registration end point while
     * the dynamic client registration is on - and which needs no authentication.
     */
    private fun mcpOAuth(): String? =
        try {
            val metadata = ontrack.mcpOAuthServer.authorizationServerMetadata()
            when {
                metadata.status != 200 || !metadata.text.trim().startsWith("{") ->
                    "its metadata (/.well-known/oauth-authorization-server) does not answer from here as the backend " +
                            "would (${metadata.status}): it and /oauth/register, /oauth/token, /oauth/revoke must be " +
                            "routed to the backend"

                !metadata.json.has("registration_endpoint") ->
                    "the dynamic client registration is off (ontrack.config.extension.mcp.oauth.dcr.enabled)"

                else -> null
            }
        } catch (ex: Exception) {
            "its metadata (/.well-known/oauth-authorization-server) cannot be read: ${ex.message}"
        }

    override fun mcpClients(): List<DemoMcpClient> =
        ontrack.mcpOAuth.grants().map { grant ->
            object : DemoMcpClient {
                override val name: String = grant.client.name
                override fun revoke() {
                    ontrack.mcpOAuth.revokeGrant(grant.id)
                }
            }
        }

    override fun authorizeMcpClient(spec: McpClientSpec) {
        val server = ontrack.mcpOAuthServer
        // The client registers itself (DCR)...
        val registration = server.register(clientName = spec.name, redirectUris = listOf(spec.redirectUri))
        check(registration.status == 201) {
            "The MCP client ${spec.name} could not be registered (${registration.status}): ${registration.text}"
        }
        val clientId = registration.json.path("client_id").asString()
        // ... the account the seed runs as approves it, as on the consent page...
        val pkce = MCPOAuthPKCE.generate()
        val outcome = ontrack.mcpOAuth.approve(
            MCPOAuthAuthorization(
                clientId = clientId,
                redirectUri = spec.redirectUri,
                codeChallenge = pkce.challenge,
                codeChallengeMethod = "S256",
                scope = "mcp",
                resource = server.resource,
                state = "demo-seed",
            )
        )
        check(outcome.error == null && outcome.redirectUri != null) {
            "The MCP client ${spec.name} could not be approved: ${outcome.error ?: "no redirect URI"}"
        }
        // ... the client gets its tokens...
        val tokens = server.exchangeCode(clientId, outcome.code, spec.redirectUri, pkce.verifier).tokens()
        // ... and uses them once, for the list of the authorized clients to show a last use
        val call = server.mcpWithBearer(tokens.accessToken, "tools/list")
        check(call.status == 200) {
            "The MCP client ${spec.name} could not call the MCP server (${call.status}): ${call.text}"
        }
    }

    /**
     * Asked of the OAuth metadata of `/mcp`, which the instance publishes only while its MCP server is
     * enabled and licensed - and which needs no authentication.
     */
    private fun mcpServer(): String? =
        try {
            val metadata = ontrack.connector.get(
                MCP_METADATA_PATH,
                headers = mapOf("Accept" to "application/json"),
                noAuth = true,
            ).body.asJson()
            if (metadata.has("resource")) {
                null
            } else {
                "its OAuth metadata of /mcp does not answer from here as the backend would"
            }
        } catch (ex: Exception) {
            "it is not enabled (ontrack.config.extension.mcp.enabled, ONTRACK_CONFIG_EXTENSION_MCP_ENABLED), " +
                    "the licence does not enable the licensed feature \"AI\" (extension.ai), or /mcp is not " +
                    "routed to the backend: ${ex.message}"
        }

    override fun setAgentWriteCeiling(ceiling: String) {
        SettingsInterface(
            connector = ontrack.connector,
            id = AGENT_WRITE_MODES_SETTINGS,
            type = AgentWriteModeSettings::class,
        ).let { settings ->
            // The ceiling of the chat is kept. Through GraphQL: the chart routes /graphql to the
            // backend, but not /rest/settings
            settings.save(settings.read().copy(mcp = ceiling))
        }
    }

    override fun setChatWriteMode(mode: String) {
        SettingsInterface(
            connector = ontrack.connector,
            id = AGENT_WRITE_MODES_SETTINGS,
            type = AgentWriteModeSettings::class,
        ).let { settings ->
            // The ceiling first: a mode is never above it. Through GraphQL: the chart routes
            // /graphql to the backend, but not /rest/settings
            settings.save(settings.read().copy(chat = mode))
        }
        val query = """
            mutation(${'$'}mode: AgentWriteMode!) {
                setAgentWriteMode(input: { channel: CHAT, mode: ${'$'}mode }) {
                    errors { message }
                }
            }
        """.trimIndent()
        val response = ontrack.connector.post(
            "/graphql",
            headers = mapOf("Content-Type" to "application/json"),
            body = mapOf("query" to query, "variables" to mapOf("mode" to mode)).asJson().toString(),
        ).body.asJson()
        val errors = response.path("errors").values() + response.path("data").path("setAgentWriteMode").path("errors").values()
        check(errors.isEmpty()) { "The write mode of the AI chat could not be set to $mode: $errors" }
    }

    /**
     * Why the licence does not allow the audit trail, `null` when it does.
     */
    private val auditTrailLicence: String? by lazy {
        try {
            if (ontrack.isLicensedFeatureEnabled(FEATURE_AUDIT_TRAIL)) {
                null
            } else {
                "the licence of the instance does not enable the licensed feature \"Audit trail\" ($FEATURE_AUDIT_TRAIL)"
            }
        } catch (ex: Exception) {
            "the licence of the instance could not be read: ${ex.message}"
        }
    }

    /**
     * Asks the state of the storage rather than uploading a probe: an evidence needs a validation
     * run, and the only ones on the instance at this point are the ones the reset is about to delete.
     */
    private fun evidenceStorage(): String? =
        try {
            when (val state = ontrack.auditTrailStorageState) {
                AuditTrailStorageState.OK -> null
                else -> "its evidence storage is ${state.rawValue} - the audit trail status page says why"
            }
        } catch (ex: Exception) {
            "the state of its evidence storage could not be read: ${ex.message}"
        }

    /**
     * Why the REST API of the audit trail cannot be reached from here, `null` when it can.
     *
     * Asked of the public keys, the one REST end point of the audit trail every authenticated user
     * reads and which writes nothing. An ingress routing only `/graphql` and `/hook` to the backend -
     * which is what the chart's does - sends the call to the Next UI instead, which answers with
     * anything but a JSON array: a 404, or a sign-in page.
     */
    private val auditTrailRest: String? by lazy {
        try {
            val keys = ontrack.connector.get(KEYS_PATH, headers = mapOf("Accept" to "application/json")).body.asJson()
            if (keys.isArray) {
                null
            } else {
                "its REST API under $AUDIT_TRAIL_REST does not answer from here as the backend would"
            }
        } catch (ex: Exception) {
            "its REST API under $AUDIT_TRAIL_REST cannot be reached from here: ${ex.message} - " +
                    "an ingress routing only /graphql and /hook to the backend does that"
        }
    }

    /**
     * The switch is only seen from outside through the global message it raises: its end point does
     * not exist while it is off, and probing it while it is on would need an entry to rewrite.
     */
    private fun tamperingSwitch(): String? =
        try {
            if (ontrack.globalMessages.any { it.content == TAMPERING_MESSAGE }) {
                null
            } else {
                "the demonstration tampering switch is off " +
                        "(ontrack.extension.audit-trail.demo-tampering.enabled, ONTRACK_EXTENSION_AUDITTRAIL_DEMOTAMPERING_ENABLED)"
            }
        } catch (ex: Exception) {
            "the global messages of the instance could not be read: ${ex.message}"
        }

    override fun openToken(name: String): DemoToken {
        ontrack.revokeToken(name)
        val value = ontrack.generateToken(name)
        return KdslDemoToken(
            name = name,
            ontrack = Ontrack(DefaultConnector(url = ontrack.connector.url, token = value)),
            agent = false,
            revoker = { ontrack.revokeToken(name) },
        )
    }

    override fun agents(): List<DemoAgent> =
        ontrack.agents.list().map { KdslDemoAgent(ontrack, it) }

    override fun registerAgent(spec: AgentSpec): DemoAgent =
        KdslDemoAgent(
            ontrack,
            ontrack.agents.register(
                slug = spec.slug,
                displayName = spec.displayName,
                tool = spec.tool,
                description = spec.description,
            )
        )

    override fun createProject(name: String, description: String): DemoProject =
        KdslDemoProject(ontrack, ontrack.createProject(name, description))

    override fun labels(): List<DemoLabel> =
        ontrack.labels().map { KdslDemoLabel(ontrack, it) }

    override fun createLabel(spec: LabelSpec): DemoLabel =
        KdslDemoLabel(
            ontrack,
            ontrack.createLabel(
                name = spec.name,
                category = spec.category,
                description = spec.description,
                color = spec.color,
            )
        )

    override fun environments(): List<DemoEnvironment> =
        ontrack.environments.list().map(::KdslDemoEnvironment)

    override fun createEnvironment(
        name: String,
        order: Int,
        description: String,
        tags: List<String>,
    ): DemoEnvironment = KdslDemoEnvironment(
        ontrack.environments.createEnvironment(
            name = name,
            order = order,
            description = description,
            tags = tags,
        )
    )

    override fun dashboards(): List<DemoDashboardHandle> =
        ontrack.dashboards()
            // The built-in dashboard cannot be deleted, and there is nothing to reset
            // about it: it is the same on every instance.
            .filter { it.userScope != DashboardContextUserScope.BUILT_IN }
            .map { KdslDemoDashboardHandle(ontrack, it.uuid, it.name) }

    override fun widgetDefinitions(): List<DemoWidgetDefinitionHandle> =
        ontrack.widgetDefinitions()
            // The drafts first: deleting a definition deletes the draft opened on it, which would
            // then be missing when its turn comes
            .sortedBy { it.state != WidgetDefinitionState.DRAFT }
            .map { KdslDemoWidgetDefinitionHandle(ontrack, it.id, it.name) }

    /**
     * Asks the validation a publication runs, which saves nothing: the query against the schema
     * and the limits of the instance, the view against its blocks.
     */
    override fun widgetDefinitionProblems(definition: DemoWidgetDefinition): List<String> =
        try {
            ontrack.validateWidgetDefinition(
                WidgetDefinitionContent(
                    name = definition.name,
                    description = definition.description,
                    query = definition.query,
                    variables = definition.variables.map { variable ->
                        WidgetDefinitionVariable(
                            name = variable.name,
                            label = variable.label,
                            type = WidgetDefinitionVariableType.valueOf(variable.type.name),
                            required = variable.required,
                            default = variable.default,
                            targets = variable.targets?.let {
                                WidgetDefinitionVariableTargets(
                                    project = it.project,
                                    branch = it.branch,
                                    name = it.name,
                                )
                            },
                        )
                    },
                    view = definition.view,
                )
            ).map { problem ->
                "[${problem.location}] ${problem.message}" +
                        (problem.line?.let { line -> " (line $line, column ${problem.column})" } ?: "")
            }
        } catch (ex: Exception) {
            // The instance does not know widget definitions, or the token may not ask: as much of
            // a refusal as a problem of the content, and as worth knowing before the reset
            listOf("The instance could not check it. The server said: ${ex.message}")
        }

    /**
     * Registers an issue in a throwaway repository and deletes it again — the real calls the
     * seed makes, so this covers the mutations existing at all (they do not, unless the mock
     * SCM is enabled) and the token being allowed to use them.
     *
     * What the server said is repeated verbatim rather than diagnosed: the first version of
     * this check asserted the property was missing, which sent the reader looking at
     * configuration when the actual answer was a 404 from an ingress that never routed the
     * REST endpoints to the backend.
     */
    override fun checkScmAvailable() {
        val probe = MockScmRepositoryContext(ontrack, PREFLIGHT_REPOSITORY)
        try {
            probe.repositoryIssue(key = "PREFLIGHT-1", message = "Checking the mock SCM is enabled")
            probe.deleteRepository()
        } catch (ex: Exception) {
            // Any failure at all: the mutations missing (the mock SCM is off), the token not
            // being an administrator's, the instance not answering. All of them mean the same
            // thing here — this instance will not take the dataset — and all of them are worth
            // knowing before the reset deletes anything.
            error(
                "The dataset needs the mock SCM for its change log, and this instance would not " +
                        "take it. Check that `ontrack.config.extension.scm.mock.enabled` " +
                        "(`ONTRACK_CONFIG_EXTENSION_SCM_MOCK_ENABLED`) is set and that the token is " +
                        "an administrator's. Nothing was deleted.\n\nThe server said:\n${ex.message}"
            )
        }
    }

    /**
     * Asks the licence rather than posting a probe: a SARIF scan needs a build to validate, and
     * the only builds on the instance at this point are the ones the reset is about to delete.
     */
    override fun checkNativeFindingsFormats() {
        val enabled = try {
            ontrack.isLicensedFeatureEnabled(FEATURE_NATIVE_FORMATS)
        } catch (ex: Exception) {
            error(
                "The dataset posts SARIF scans, and the licence of this instance could not be read " +
                        "to check it allows them. Nothing was deleted.\n\nThe server said:\n${ex.message}"
            )
        }
        check(enabled) {
            "The dataset posts SARIF scans, which need the licensed feature \"Native scanner formats\" " +
                    "($FEATURE_NATIVE_FORMATS), and the licence of this instance does not enable it. " +
                    "Nothing was deleted."
        }
    }

    /**
     * Asks the licence, as [checkNativeFindingsFormats] does: both features, because the estates
     * need the scorecard one and the readings of an estate read up to an environment need the
     * environments one - without it they all read "not licensed".
     */
    override fun checkScorecardLicensed() {
        listOf(
            FEATURE_SCORECARD to "Delivery scorecard",
            FEATURE_ENVIRONMENTS to "Environments",
        ).forEach { (feature, name) ->
            val enabled = try {
                ontrack.isLicensedFeatureEnabled(feature)
            } catch (ex: Exception) {
                error(
                    "The dataset creates estates of the delivery scorecard, and the licence of this " +
                            "instance could not be read to check it allows them. Nothing was deleted." +
                            "\n\nThe server said:\n${ex.message}"
                )
            }
            check(enabled) {
                "The dataset creates estates of the delivery scorecard, which need the licensed feature " +
                        "\"$name\" ($feature), and the licence of this instance does not enable it. " +
                        "Nothing was deleted."
            }
        }
    }

    /**
     * None on an instance whose licence does not allow the estates: the listing itself is refused
     * there, and the reset must still be able to run against such an instance with a dataset
     * which declares none.
     */
    override fun estates(): List<DemoEstate> =
        if (ontrack.isLicensedFeatureEnabled(FEATURE_SCORECARD)) {
            ontrack.estates.list().map(::KdslDemoEstate)
        } else {
            emptyList()
        }

    override fun createEstate(spec: EstateSpec) {
        ontrack.estates.create(
            name = spec.name,
            labels = spec.labels,
            description = spec.description,
            marker = when (val marker = spec.marker) {
                null -> null
                is EstateMarkerSpec.Promotion -> EstateMarker.Promotion(marker.level)
                is EstateMarkerSpec.Environment -> EstateMarker.Environment(marker.environment, marker.qualifier)
            },
            readings = spec.readings.map {
                EstateReadingConfig(key = it.key, windowDays = it.windowDays, target = it.target)
            },
            security = EstateSecurity(
                expectedKinds = spec.security.expectedKinds.map { FindingKind.safeValueOf(it.name) },
                freshnessDays = spec.security.freshnessDays,
                criticalTargetDays = spec.security.criticalTargetDays,
                highTargetDays = spec.security.highTargetDays,
            ),
        )
    }

    /**
     * A dashboard bringing widget definitions goes through `applyDashboards`, the one call which
     * saves the definitions and the dashboard together: the definitions are found by name and
     * updated, or created under an ID derived from their name, shared and published, and the
     * widgets naming them are stored with that ID. A dashboard without any is saved as it always
     * was.
     */
    override fun saveDashboard(dashboard: DemoDashboard) {
        if (dashboard.widgetDefinitions.isNotEmpty()) {
            ontrack.applyDashboards(dashboard.asYaml())
            return
        }
        ontrack.saveDashboard(
            uuid = dashboard.uuid,
            name = dashboard.name,
            widgets = dashboard.widgets.map {
                DashboardWidget(
                    uuid = it.uuid,
                    key = it.key,
                    config = it.config,
                    layout = DashboardWidgetLayout(
                        x = it.layout.x,
                        y = it.layout.y,
                        w = it.layout.w,
                        h = it.layout.h,
                    ),
                )
            },
        )
    }

    companion object {
        /**
         * Repository the pre-flight check writes to and deletes again, named so that one
         * left behind by an interrupted run is recognisable.
         */
        const val PREFLIGHT_REPOSITORY = "demo-seed-preflight"

        /**
         * *Agents admitted*, on a promotion level (#2026).
         */
        const val AGENTS_ADMITTED_PROPERTY = "net.nemerosa.ontrack.extension.general.AgentsAdmittedPropertyType"

        /** The not-granted medals of a project: `{"enabled": true}` shows them on its branches. */
        const val NOT_GRANTED_MEDALS_PROPERTY = "net.nemerosa.ontrack.extension.general.NotGrantedMedalsPropertyType"

        /** The branching model of a project, which gives a project on the mock SCM its branch model. */
        const val BRANCHING_MODEL_PROPERTY = "net.nemerosa.ontrack.extension.scm.branching.BranchingModelPropertyType"

        /**
         * How long the seed waits for the server to compute the assisted change of a build.
         */
        val ASSISTED_CHANGE_TIMEOUT: Duration = Duration.ofSeconds(60)

        /**
         * How long a promotion workflow may take, from the promotion to its last node. The demo's
         * runs two Jenkins jobs of a second or two each, and a deployment.
         */
        val WORKFLOW_TIMEOUT: Duration = Duration.ofMinutes(2)

        /**
         * How long the notification of an `http` call may wait in the queue before it is sent, on top
         * of the timeout of the call: the calls of the dataset run on the notification queue, each
         * holding a consumer while it waits for what it started.
         */
        val HTTP_CALL_QUEUE_DELAY: Duration = Duration.ofMinutes(2)

        /**
         * The results of a notification record which is not finished yet.
         */
        val UNFINISHED_RESULTS = setOf("ONGOING", "ASYNC")

        /**
         * The release property carries the version a build shows as its display name.
         */
        const val RELEASE_PROPERTY = "net.nemerosa.ontrack.extension.general.ReleasePropertyType"

        /**
         * The CHML validation data type, by its FQCN - `createValidationStampById` does not read the
         * `chml` alias the CI configuration accepts.
         */
        const val CHML_DATA_TYPE = CHML_DATA_TYPE_ID

        /**
         * The event a promotion level's workflow subscription listens to, so that promoting a
         * build runs the workflow.
         */
        const val NEW_PROMOTION_RUN_EVENT = "new_promotion_run"

        /** Event of a stuck validation (#2293) */
        const val VALIDATION_STUCK_EVENT = "validation_stuck"

        /** Mail notification channel */
        const val MAIL_CHANNEL = "mail"

        /**
         * The notification channel a promotion level's workflow subscription sends to, and whose
         * notification of a build carries the ID of the workflow instance it started.
         */
        const val WORKFLOW_CHANNEL = "workflow"

        /**
         * The licensed feature the native formats of the security scans - SARIF, Trivy JSON - need.
         */
        const val FEATURE_NATIVE_FORMATS = "extension.findings.native-formats"

        /**
         * The licensed feature the estates of the delivery scorecard need.
         */
        const val FEATURE_SCORECARD = "extension.scorecard"

        /**
         * The licensed feature the environments need - and the readings of an estate read up to one.
         */
        const val FEATURE_ENVIRONMENTS = "extension.environments"

        /**
         * The licensed feature of the audit trail.
         */
        const val FEATURE_AUDIT_TRAIL = "extension.audit-trail"

        /**
         * Root of the REST API of the audit trail, where evidence is uploaded and an entry tampered
         * with.
         */
        const val AUDIT_TRAIL_REST = "/rest/extension/audit-trail/"

        /**
         * The public keys of the instance: the end point the reachability of [AUDIT_TRAIL_REST] is
         * asked of.
         */
        const val KEYS_PATH = "${AUDIT_TRAIL_REST}keys"

        /** The OAuth protected resource metadata of the MCP server (RFC 9728) */
        const val MCP_METADATA_PATH = "/.well-known/oauth-protected-resource/mcp"

        /** ID of the settings holding the ceilings of the agent write modes */
        const val AGENT_WRITE_MODES_SETTINGS = "agent-write-modes"

        /**
         * The global message the instance shows while the demonstration tampering switch is on -
         * `AuditTrailMessage` on the server side, and the one outward sign of the switch.
         */
        const val TAMPERING_MESSAGE =
            "This instance allows trail tampering for demonstration: its trails prove nothing."
    }
}

/**
 * @property ontrack The instance, as seen through the token
 * @property agent Whether the token is an agent's, which may not do everything the seed does through a
 * token of its own account - backdating a build above all
 */
private class KdslDemoToken(
    override val name: String,
    val ontrack: Ontrack,
    val agent: Boolean,
    private val revoker: () -> Unit,
) : DemoToken {

    override fun revoke() = revoker()

    override fun callMcpTool(tool: String, arguments: Map<String, String>): JsonNode {
        val result = mcpCall(ontrack.connector, "tools/call", mapOf("name" to tool, "arguments" to arguments))
        val text = result.path("content").path(0).path("text").asString("")
        check(!result.path("isError").asBoolean(false)) { "The MCP tool $tool failed: $text" }
        return runCatching { text.parseAsJson() }.getOrElse { mapOf("text" to text).asJson() }
    }
}

/**
 * Settings of the ceilings of the agent write modes (#2305), as the API takes them
 */
@com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
data class AgentWriteModeSettings(
    val mcp: String = "READ_ONLY",
    val chat: String = "READ_ONLY",
)

/**
 * One JSON-RPC call of the MCP server, `POST /mcp`, through a connector - its token and its session
 * headers. The server is stateless: no initialisation is needed.
 *
 * @return The `result` of the answer
 */
private fun mcpCall(connector: Connector, method: String, params: Map<String, Any?>): JsonNode {
    val body = mapOf("jsonrpc" to "2.0", "id" to 1, "method" to method, "params" to params).asJson().toString()
    val response = connector.post(
        "/mcp",
        headers = mapOf(
            "Content-Type" to "application/json",
            "Accept" to "application/json, text/event-stream",
            "MCP-Protocol-Version" to MCP_PROTOCOL_VERSION,
            "User-Agent" to "yontrack-demo-seed",
        ),
        body = body,
    )
    val text = response.body.asText().trim()
    val json = if (text.startsWith("{")) text.parseAsJson() else
        text.lines().first { it.startsWith("data:") }.removePrefix("data:").trim().parseAsJson()
    check(!json.has("error")) { "The MCP server refused $method: ${json.path("error")}" }
    return json.path("result")
}

/** The MCP protocol version the seed speaks */
private const val MCP_PROTOCOL_VERSION = "2025-06-18"

private class KdslDemoAgent(
    private val admin: Ontrack,
    private val agent: Agent,
) : DemoAgent {

    override val identifier: String get() = agent.email

    override fun delete() = agent.delete()

    override fun setWriteMode(mode: String) {
        val query = """
            mutation(${'$'}mode: AgentWriteMode!, ${'$'}agentId: Int) {
                setAgentWriteMode(input: { channel: MCP, mode: ${'$'}mode, agentId: ${'$'}agentId }) {
                    errors { message }
                }
            }
        """.trimIndent()
        val response = admin.connector.post(
            "/graphql",
            headers = mapOf("Content-Type" to "application/json"),
            body = mapOf("query" to query, "variables" to mapOf("mode" to mode, "agentId" to agent.id)).asJson().toString(),
        ).body.asJson()
        val errors = response.path("errors").values() + response.path("data").path("setAgentWriteMode").path("errors").values()
        check(errors.isEmpty()) { "The write mode of ${agent.email} could not be set to $mode: $errors" }
    }

    override fun generateToken(name: String, readOnly: Boolean): DemoAgentToken {
        val value = agent.generateToken(name, readOnly = readOnly)
        return object : DemoAgentToken {
            override fun inSession(session: AgentSessionSpec): DemoToken =
                KdslDemoToken(
                    name = name,
                    ontrack = admin.withToken(value, agentSession = session.id, agentSessionLink = session.link),
                    agent = true,
                    revoker = { agent.revokeToken(name) },
                )
        }
    }
}

private class KdslDemoEstate(val estate: Estate) : DemoEstate {

    override val name: String get() = estate.name

    override fun delete() = estate.delete()
}

private class KdslDemoDashboardHandle(
    private val ontrack: Ontrack,
    private val uuid: String,
    override val name: String,
) : DemoDashboardHandle {

    override fun delete() = ontrack.deleteDashboard(uuid)
}

private class KdslDemoWidgetDefinitionHandle(
    private val ontrack: Ontrack,
    private val id: String,
    override val name: String,
) : DemoWidgetDefinitionHandle {

    /**
     * The refusal of a definition in use is a user error of the mutation, which the KDSL reports
     * with the class of its exception: any other error is one, and stops the reset.
     */
    override fun delete(): Boolean =
        try {
            ontrack.deleteWidgetDefinition(id)
            true
        } catch (ex: GraphQLClientException) {
            if (IN_USE in ex.message.orEmpty()) false else throw ex
        }

    private companion object {
        const val IN_USE = "WidgetDefinitionInUseException"
    }
}

private class KdslDemoAccountGroup(val group: AccountGroup) : DemoAccountGroup {

    override val name: String get() = group.name
}

private class KdslDemoProject(
    val ontrack: Ontrack,
    val project: Project,
) : DemoProject {

    override val name: String get() = project.name

    override fun grantRole(group: DemoAccountGroup, role: DemoProjectRole) =
        ontrack.admin.grantProjectRoleToAccountGroup(project, (group as KdslDemoAccountGroup).group, role.id)

    /**
     * The mock SCM repository this project reads its change logs from, once
     * [configureScm] has pointed it at one.
     */
    var scm: MockScmRepositoryContext? = null
        private set

    override fun delete() = project.delete()

    override fun createBranch(name: String, description: String): DemoBranch =
        KdslDemoBranch(this, project.createBranch(name, description))

    /**
     * Empties the repository before declaring anything in it: the mock SCM holds its
     * repositories on the server, where they outlive the projects the reset deletes, so a
     * second run would otherwise register its commits on top of the first run's and give
     * every one of them a different id.
     */
    override fun configureScm(scm: ScmSpec) {
        val repository = MockScmRepositoryContext(ontrack, scm.repository)
        repository.deleteRepository()
        scm.issues.forEach { issue ->
            repository.repositoryIssue(key = issue.key, message = issue.summary, type = issue.type)
        }
        project.mockScmProjectProperty = scm.repository
        if (scm.branchingModel.isNotEmpty()) {
            project.setProperty(
                KdslDemoTarget.BRANCHING_MODEL_PROPERTY,
                mapOf("patterns" to scm.branchingModel.map { (name, value) -> mapOf("name" to name, "value" to value) }),
            )
        }
        this.scm = repository
    }

    override fun markAsFavourite() = project.favourite()

    override fun setLabels(labels: List<DemoLabel>) {
        project.setLabels(labels.map { (it as KdslDemoLabel).label.id })
    }

    override fun enableNotGrantedMedals() {
        project.setProperty(KdslDemoTarget.NOT_GRANTED_MEDALS_PROPERTY, mapOf("enabled" to true))
    }

    override fun recomputeScorecard() {
        project.recomputeScorecardAndWait(timeout = Duration.ofMinutes(2))
    }
}

private class KdslDemoLabel(
    private val ontrack: Ontrack,
    val label: Label,
) : DemoLabel {

    override val display: String get() = label.display

    override fun delete() = ontrack.deleteLabel(label.id)
}

private class KdslDemoBranch(
    private val project: KdslDemoProject,
    val branch: Branch,
) : DemoBranch {

    override val name: String get() = branch.name

    private var scmBranch: String? = null

    private val promotionLevels = mutableMapOf<String, PromotionLevel>()
    private val validationStamps = mutableMapOf<String, ValidationStamp>()

    override fun configureScmBranch(scmBranch: String) {
        branch.mockScmBranchProperty = scmBranch
        this.scmBranch = scmBranch
    }

    override fun markAsFavourite() = branch.favourite()

    override fun shareBuildFilter(filter: BuildFilterSpec) {
        branch.shareBuildFilter(filter.name, filter.data)
    }

    override fun registerCommit(commit: CommitSpec): String {
        val repository = requireNotNull(project.scm) {
            "No SCM configured on ${project.name}"
        }
        val scmBranch = requireNotNull(scmBranch) {
            "No SCM branch configured on ${project.name}/$name"
        }
        return repository.repositoryCommit(
            message = commit.message,
            branch = scmBranch,
            author = commit.author.name,
            authorEmail = commit.author.email,
        )
    }

    override fun createPromotionLevel(name: String, description: String, workflow: WorkflowSpec?) {
        val promotionLevel = branch.createPromotionLevel(name, description)
        // Kept as they are created, because the auto promotion property is written with entity IDS
        // and there is no other way back from a name to one without a further query per lookup.
        promotionLevels[name] = promotionLevel
        workflow?.let {
            NotificationsMgt(promotionLevel.connector).subscribe(
                name = "workflow",
                channel = KdslDemoTarget.WORKFLOW_CHANNEL,
                channelConfig = mapOf("workflow" to Yaml().read(it.yaml).first()),
                events = listOf(KdslDemoTarget.NEW_PROMOTION_RUN_EVENT),
                projectEntity = promotionLevel,
            )
        }
    }

    override fun subscribeHttpCall(promotionLevel: String, spec: HttpCallSpec) {
        val level = promotionLevels.getValue(promotionLevel)
        NotificationsMgt(level.connector).subscribe(
            name = spec.name,
            channel = HttpNotificationChannelConfig.CHANNEL,
            channelConfig = HttpNotificationChannelConfig(
                config = spec.config,
                method = spec.method,
                path = spec.path,
                body = spec.body,
                successCondition = spec.successCondition,
                failureCondition = spec.failureCondition,
                statusUrl = spec.statusUrl,
                intervalSeconds = spec.intervalSeconds,
                timeoutSeconds = spec.timeoutSeconds,
            ),
            events = listOf(KdslDemoTarget.NEW_PROMOTION_RUN_EVENT),
            projectEntity = level,
        )
    }

    override fun createValidationStamp(
        name: String,
        description: String,
        findings: FindingsThresholdsSpec?,
        tests: Boolean,
        chml: CHMLSpec?,
        onPromotion: OnPromotionSpec?,
        dataType: DataTypeSpec?,
    ) {
        validationStamps[name] = if (tests) {
            branch.createTestSummaryValidationStamp(name = name, description = description)
        } else if (onPromotion != null) {
            branch.createOnPromotionValidationStamp(
                name = name,
                description = description,
                project = onPromotion.project,
                qualifier = onPromotion.qualifier,
                promotion = onPromotion.promotion,
            )
        } else if (findings != null) {
            branch.createFindingsValidationStamp(
                name = name,
                description = description,
                warningLevel = findings.warningLevel.name,
                warningValue = findings.warningValue,
                failedLevel = findings.failedLevel.name,
                failedValue = findings.failedValue,
            )
        } else {
            branch.createValidationStamp(
                name = name,
                description = description,
                dataType = chml?.let { KdslDemoTarget.CHML_DATA_TYPE } ?: dataType?.id,
                // The form shape, which is what `createValidationStampById` parses
                dataTypeConfig = chml?.let {
                    mapOf(
                        "failedLevel" to it.failedLevel.name,
                        "failedValue" to it.failedValue,
                        "warningLevel" to it.warningLevel.name,
                        "warningValue" to it.warningValue,
                        "warningPassesAutoPromotion" to it.warningPassesAutoPromotion,
                    )
                } ?: dataType?.config,
            )
        }
    }

    override fun setAutoPromotion(promotionLevel: String, spec: AutoPromotionSpec) {
        // `validate` has already ruled out a name the branch does not declare, so a miss here is a
        // fault in the seed's own ordering rather than in the dataset - hence `getValue`.
        promotionLevels.getValue(promotionLevel).autoPromotion = AutoPromotionProperty(
            validationStamps = spec.validationStamps.map { validationStamps.getValue(it).id },
            promotionLevels = spec.promotionLevels.map { promotionLevels.getValue(it).id },
            include = spec.include,
            exclude = spec.exclude,
        )
    }

    override fun setPromotionDependencies(promotionLevel: String, dependencies: List<String>) {
        promotionLevels.getValue(promotionLevel).promotionDependencies = dependencies
    }

    override fun setPreviousPromotionCondition(promotionLevel: String, required: Boolean) {
        promotionLevels.getValue(promotionLevel).previousPromotionCondition = required
    }

    override fun admitAgents(promotionLevel: String) {
        promotionLevels.getValue(promotionLevel)
            .setProperty(KdslDemoTarget.AGENTS_ADMITTED_PROPERTY, mapOf("admitted" to true))
    }

    override fun setAssistedBuildsRequire(promotionLevel: String, validationStamps: List<String>) {
        promotionLevels.getValue(promotionLevel).assistedBuildsRequire = validationStamps
    }

    override fun restrictEvidenceToNonAgents(validationStamp: String) {
        validationStamps.getValue(validationStamp).nonAgentEvidence = true
    }

    override fun setValidationSchedule(
        validationStamp: String,
        cron: String,
        latestBuild: Boolean,
        timeZone: String?,
        triggerText: String?,
    ) {
        validationStamps.getValue(validationStamp).validationSchedule = ValidationScheduleProperty(
            cron = cron,
            timeZone = timeZone,
            runsOn = if (latestBuild) "LATEST_BUILD" else null,
            triggerText = triggerText,
        )
    }

    override fun setValidationTimeout(validationStamp: String, minutes: Int) {
        validationStamps.getValue(validationStamp).validationTimeout = ValidationTimeoutProperty(minutes = minutes)
    }

    override fun subscribeValidationStuckMail(validationStamp: String, to: String) {
        val stamp = validationStamps.getValue(validationStamp)
        NotificationsMgt(stamp.connector).subscribe(
            name = "stuck-alert",
            channel = KdslDemoTarget.MAIL_CHANNEL,
            channelConfig = mapOf(
                "to" to to,
                "subject" to "Stuck validation \${validationStamp} on \${project}/\${branch}",
            ),
            events = listOf(KdslDemoTarget.VALIDATION_STUCK_EVENT),
            projectEntity = stamp,
        )
    }

    override fun createBuild(name: String, description: String, creation: LocalDateTime, token: DemoToken?): DemoBuild {
        // Through the token, the branch is the same one seen by another actor: everything done
        // through the build created there is written to its trail as the token's
        val actor = token as KdslDemoToken?
        val target = actor?.ontrack
            ?.findBranchByName(project.name, this.name)
            ?: branch
        val created = target.createBuild(name, description)
        // Yontrack stamps a build with the time it is created, so the demo's history has
        // to be backdated in a second call - by a person when the build is an agent's, since the
        // agent policy denies an agent the edition of a build. The signature keeps its actor.
        val build = if (actor?.agent == true) {
            created.asSeenBy(project.ontrack).updateCreationTime(creation)
            created
        } else {
            created.updateCreationTime(creation)
        }
        return KdslDemoBuild(build, project.ontrack)
    }

    override fun deleteValidationStamp(name: String) {
        validationStamps.getValue(name).delete()
    }
}

/**
 * @property build The build, as seen by whoever created it - the token of the pipeline, when it has
 * one
 * @property admin The instance, as seen by the account the seed runs as: what a person does to the
 * build goes through it
 */
private class KdslDemoBuild(val build: Build, private val admin: Ontrack) : DemoBuild {

    override val name: String get() = build.name

    override fun setRelease(release: String) {
        build.setProperty(KdslDemoTarget.RELEASE_PROPERTY, mapOf("name" to release))
    }

    override fun promote(promotionLevel: String, description: String, at: LocalDateTime, byPerson: Boolean) {
        (if (byPerson) build.asSeenBy(admin) else build).promote(promotionLevel, description, at)
    }

    /**
     * Finds the run through the notification the promotion sent to the `workflow` channel: it is the
     * only one of the build - whose ID is new on every reset - and its output carries the ID of the
     * workflow instance, which is then polled until it has finished.
     */
    override fun promoteThroughWorkflow(
        promotionLevel: String,
        description: String,
        at: LocalDateTime,
        byPerson: Boolean,
    ): WorkflowRun {
        promote(promotionLevel, description, at, byPerson)
        val workflow = "The workflow of $promotionLevel on build ${build.name}"
        val instanceId = pollUntil(KdslDemoTarget.WORKFLOW_TIMEOUT, intervalMs = 500, { "$workflow did not start" }) {
            admin.notifications.notificationRecords(
                channel = KdslDemoTarget.WORKFLOW_CHANNEL,
                projectEntityType = GraphQLProjectEntityType.BUILD,
                projectEntityId = build.id.toInt(),
            ).firstNotNullOfOrNull { record ->
                record.result.output?.getTextField("workflowInstanceId")?.takeIf { it.isNotBlank() }
            }
        }
        val instance = pollUntil(KdslDemoTarget.WORKFLOW_TIMEOUT, intervalMs = 500, { "$workflow did not finish" }) {
            admin.workflows.workflowInstance(instanceId)?.takeIf { it.finished }
        }
        return WorkflowRun(
            outcome = if (instance.status == WorkflowInstanceStatus.SUCCESS) {
                WorkflowOutcome.SUCCESS
            } else {
                WorkflowOutcome.ERROR
            },
            errors = instance.nodesExecutions
                .filter { it.status == WorkflowInstanceNodeStatus.ERROR }
                .map { "${it.id}: ${it.error}" },
        )
    }

    /**
     * Polls the `http` notification records of the build until every one of them has finished: the
     * build ID is new on every reset, and the build is promoted once to a level calling an API in the
     * dataset, so they are the calls of its promotions.
     */
    override fun awaitHttpCall(promotionLevel: String, spec: HttpCallSpec): HttpCallRun {
        val what = "The ${spec.name} call of the promotion of build ${build.name} to $promotionLevel"
        // The time the call is allowed, and the time its notification may wait in the queue
        val timeout = Duration.ofSeconds(spec.timeoutSeconds.toLong()).plus(KdslDemoTarget.HTTP_CALL_QUEUE_DELAY)
        val records = pollUntil(timeout, intervalMs = 1000, { "$what did not finish" }) {
            admin.notifications.notificationRecords(
                channel = HttpNotificationChannelConfig.CHANNEL,
                projectEntityType = GraphQLProjectEntityType.BUILD,
                projectEntityId = build.id.toInt(),
            ).takeIf { records ->
                records.isNotEmpty() && records.none { it.result.type in KdslDemoTarget.UNFINISHED_RESULTS }
            }
        }
        return HttpCallRun(
            succeeded = records.all { it.result.type == "OK" },
            attempts = records.sumOf { it.result.output?.path("attempts")?.asInt(0) ?: 0 },
            message = records.firstOrNull { it.result.type != "OK" }
                ?.let { "${it.result.type}: ${it.result.message}" },
        )
    }

    override fun validate(
        validationStamp: String,
        status: ValidationStatus,
        description: String,
        at: LocalDateTime,
        byPerson: Boolean,
        data: RunDataSpec?,
    ): DemoValidationRun {
        val validator = if (byPerson) build.asSeenBy(admin) else build
        return KdslDemoValidationRun(
            if (data != null) {
                validator.validateWithData(
                    validationStamp = validationStamp,
                    dataTypeId = data.dataTypeId,
                    data = data.data,
                    status = status.name,
                    description = description,
                    dateTime = at,
                )
            } else {
                validator.validate(validationStamp, status.name, description, at)
            },
            admin,
        )
    }

    override fun startValidation(validationStamp: String, at: LocalDateTime, url: String?) {
        build.startValidation(validationStamp, url = url, dateTime = at)
    }

    /**
     * Polls the property, as the account the seed runs as: the server writes it in the background
     * once the commit property is set, `UNKNOWN` for the first build of a branch.
     */
    override fun awaitAssistedChange() {
        val asAdmin = build.asSeenBy(admin)
        pollUntil(KdslDemoTarget.ASSISTED_CHANGE_TIMEOUT, intervalMs = 250, { "The assisted change of build ${build.name} was not computed" }) {
            asAdmin.assistedChange
        }
    }

    override fun scan(scan: ScanSpec, report: JsonNode, at: LocalDateTime) {
        build.validateWithFindings(
            validation = scan.validationStamp,
            format = FindingsReportFormat.valueOf(scan.format.name),
            report = report,
            kind = FindingKind.safeValueOf(scan.kind.name),
            scanner = scan.scanner,
            description = scan.description.ifBlank { null },
            dateTime = at,
            component = scan.component,
        )
    }

    override fun validateWithTests(run: TestRunSpec, at: LocalDateTime) {
        // Through the one mutation taking data AND a date: the typed `validateBuildByIdWithTests`
        // stamps the run with the moment of the call
        build.validateWithTestSummary(
            validation = run.validationStamp,
            description = run.description,
            testSummary = TestSummary(passed = run.passed, skipped = run.skipped, failed = run.failed),
            dateTime = at,
        )
    }

    override fun linkTo(build: DemoBuild, qualifier: String) {
        this.build.linkTo((build as KdslDemoBuild).build, qualifier)
    }

    override fun setCommit(commitId: String) {
        build.mockScmBuildCommitProperty = commitId
    }

    override fun tamper(spec: TamperingSpec) {
        val entry = build.trail?.entries?.find { it.seq == spec.seq }
            ?: error("The trail of build ${build.name} has no entry ${spec.seq} to tamper with")
        check(entry.type == spec.type) {
            "Entry ${spec.seq} of the trail of build ${build.name} is ${entry.type}, not ${spec.type}: " +
                    "the dataset describes another trail than the one the server wrote"
        }
        val payload = entry.payload.deepCopy() as ObjectNode
        spec.payload.forEach { (name, value) -> payload.set(name, value.asJson()) }
        admin.connector.put(
            path = "${KdslDemoTarget.AUDIT_TRAIL_REST}demo-tampering/builds/${build.id}/entries/${spec.seq}/payload",
            body = payload,
        )
    }
}

/**
 * @property run The run, as seen by whoever created it - see [KdslDemoBuild.build]
 */
private class KdslDemoValidationRun(
    private val run: ValidationRun,
    private val admin: Ontrack,
) : DemoValidationRun {

    override fun attachEvidence(spec: EvidenceSpec, content: ByteArray): DemoEvidence {
        val evidence = run.attachEvidence(
            EvidenceFile(
                fileName = spec.fileName,
                content = content,
                mediaType = spec.mediaType,
                sourceTool = spec.sourceTool,
                sourceVersion = spec.sourceVersion,
                sourceUrl = spec.sourceUrl,
                // Claimed as a pipeline would, so that the trail shows a digest checked on upload
                externalDigest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)),
            )
        )
        return KdslDemoEvidence(run = asAdmin(), id = evidence.id)
    }

    override fun changeStatus(change: StatusChangeSpec) {
        asAdmin().changeStatus(change.status.name, change.description)
    }

    /**
     * The same run, as seen by the account the seed runs as.
     */
    private fun asAdmin() = ValidationRun(
        connector = admin.connector,
        id = run.id,
        description = run.description,
        data = run.data,
        statuses = run.statuses,
        time = run.time,
    )
}

/**
 * @property run The run of the evidence, as seen by the account the seed runs as
 */
private class KdslDemoEvidence(
    private val run: ValidationRun,
    private val id: Int,
) : DemoEvidence {

    /**
     * Through the run as the account the seed runs as sees it: an evidence deletes itself through
     * the connector which read it, and the one returned by the upload is the token's.
     */
    override fun delete() {
        run.evidence.single { it.id == id }.delete()
    }
}

private class KdslDemoEnvironment(val environment: Environment) : DemoEnvironment {

    override val name: String get() = environment.name

    override fun delete() = environment.delete()

    override fun createSlot(project: DemoProject, qualifier: String, description: String): DemoSlot =
        KdslDemoSlot(
            environment.createSlot(
                project = (project as KdslDemoProject).project,
                qualifier = qualifier,
                description = description,
            )
        )
}

private class KdslDemoSlot(val slot: Slot) : DemoSlot {

    /**
     * Runs the pipeline as far as [stopAt] says: all the way through, so the slot shows a
     * deployed build rather than one waiting for something to happen to it - or only up to
     * [DeploymentStop.RUNNING], which is the one state in which the deployment can still be
     * completed or cancelled by a person.
     */
    override fun deploy(
        build: DemoBuild,
        stopAt: DeploymentStop,
        times: DeploymentTimes?,
        message: String?,
        overrides: List<RuleOverrideSpec>,
        token: DemoToken?,
    ) {
        // The same slot, as seen by whoever runs the deployment: an agent, in its session
        val actor = (token as KdslDemoToken?)?.let { slot.asSeenBy(it.ontrack) } ?: slot
        // Backdated through the dates the pipeline mutations take, each step at its own time: the
        // scorecard's readings of an environment are the durations between them
        val pipeline = actor.createPipeline((build as KdslDemoBuild).build, dateTime = times?.start)
        // Before it starts: an override is what lets it
        overrides.forEach { pipeline.overrideRule(it.rule, it.message) }
        when (stopAt) {
            // A candidate is left exactly where it was created: what the slot's rules refuse is the
            // whole content of that deployment, and starting it would either fail or hide it.
            DeploymentStop.CANDIDATE -> Unit
            // Cancelled before it started, as a person does with a candidate nobody wants any more
            DeploymentStop.CANCELLED -> pipeline.cancel(
                reason = message ?: "Cancelled.",
                dateTime = times?.end,
            )

            DeploymentStop.RUNNING -> pipeline.startDeploying(dateTime = times?.running)
            DeploymentStop.DONE -> pipeline.startDeploying(dateTime = times?.running)
                .finishDeployment(dateTime = times?.end)

            DeploymentStop.FAILED -> pipeline.startDeploying(dateTime = times?.running)
                .fail(message = message, dateTime = times?.end)
        }
    }

    override fun admitAgents() {
        slot.update(agentsAdmitted = true)
    }

    override fun addAdmissionRule(spec: SlotAdmissionRuleSpec) {
        slot.addAdmissionRule(
            ruleId = spec.ruleId,
            ruleConfig = spec.config.asJson(),
            name = spec.name,
        )
    }

    override fun addWorkflow(spec: SlotWorkflowSpec) {
        slot.addWorkflow(
            trigger = SlotPipelineStatus.valueOf(spec.trigger),
            workflowYaml = spec.yaml,
        )
    }
}

/**
 * The same build, as seen by another client - its calls are made, and signed, as that client.
 */
private fun Build.asSeenBy(ontrack: Ontrack): Build =
    Build(
        connector = ontrack.connector,
        branch = branch,
        id = id,
        name = name,
        description = description,
    )

/**
 * The same slot, as seen by another client - its calls are made, and signed, as that client.
 */
private fun Slot.asSeenBy(ontrack: Ontrack): Slot =
    Slot(
        connector = ontrack.connector,
        id = id,
        environment = environment,
        project = project,
        qualifier = qualifier,
        description = description,
        agentsAdmitted = agentsAdmitted,
    )

/**
 * Polls [poll] every [intervalMs] until it gives a value, and fails once [timeout] has passed, with
 * [failure] saying what did not happen.
 */
private fun <T : Any> pollUntil(timeout: Duration, intervalMs: Long, failure: () -> String, poll: () -> T?): T {
    val deadline = System.currentTimeMillis() + timeout.toMillis()
    while (true) {
        poll()?.let { return it }
        check(System.currentTimeMillis() < deadline) { "${failure()} within ${timeout.seconds} seconds" }
        Thread.sleep(intervalMs)
    }
}
