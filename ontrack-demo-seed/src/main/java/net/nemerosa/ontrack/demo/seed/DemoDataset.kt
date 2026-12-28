package net.nemerosa.ontrack.demo.seed

import net.nemerosa.ontrack.json.getRequiredTextField
import net.nemerosa.ontrack.json.getTextField
import net.nemerosa.ontrack.yaml.Yaml
import tools.jackson.databind.JsonNode
import java.time.LocalDateTime

/**
 * Everything the demo shows, as plain data.
 *
 * Keeping the dataset declarative means the seed program itself has no content in it, and
 * a feature that wants a demo adds entries here rather than steps to a procedure.
 */
data class DemoDataset(
    val projects: List<ProjectSpec>,
    /**
     * Labels, which are instance-level and not owned by any project: several projects carry
     * the same label, which is the whole point of one. They are declared here and named by
     * [ProjectSpec.labels], the way a slot names its project.
     */
    val labels: List<LabelSpec> = emptyList(),
    val environments: List<EnvironmentSpec> = emptyList(),
    /**
     * Deployments, run in the order they are declared, after every slot exists.
     *
     * They sit here rather than on the slot because their order is a fact about the demo as
     * a whole and not about one slot: an `environment` admission rule asks what is deployed
     * in another slot *right now*, so "staging, then production, then staging again" is a
     * sequence no per-slot list can express.
     */
    val deployments: List<DeploymentSpec> = emptyList(),
    /**
     * The dashboards of the demo, shared with every user, each with the widget definitions it
     * brings. Saved once everything they show exists.
     */
    val dashboards: List<DemoDashboard> = emptyList(),
    /**
     * Estates of the delivery scorecard. Created last, once every project carries its labels and
     * every deployment has run, and followed by a recompute of every project's scorecard: a
     * scorecard is only computed daily, and a demo whose scorecards read "not computed yet" until
     * the next night shows nothing of it.
     */
    val estates: List<EstateSpec> = emptyList(),
    /**
     * Registered agents, owned by the account the seed runs as. They are accounts rather than
     * projects, so they outlive the projects the reset deletes: the reset deletes the ones the dataset
     * declares - and only those, an agent somebody else registered on the instance is theirs - and
     * registers them again, each with a token the seed acts through - see [AgentSessionSpec].
     */
    val agents: List<AgentSpec> = emptyList(),
    /**
     * HTTP configurations, which the `http` subscriptions of [PromotionLevelSpec.httpCalls] name. They
     * belong to the instance rather than to a project, so they outlive the projects the reset deletes:
     * the seed creates them, or overwrites them, before the projects.
     */
    val httpConfigurations: List<HttpConfigurationSpec> = emptyList(),
    /**
     * Account groups, which [ProjectSpec.groupRoles] grant project roles to. They belong to the
     * instance rather than to a project, so they outlive the projects the reset deletes - and the
     * roles they hold on a project go with it. Found by name, or created, before the reset: never
     * deleted, since a group may have members the instance maps to it.
     */
    val groups: List<AccountGroupSpec> = emptyList(),
    /**
     * Writes of an agent through the MCP server of the instance (#2305), before the estates: some run at once,
     * in the `auto` write mode, and are in the history of the agent actions; the others are left
     * waiting for the approval of the account the seed runs as, in the `confirm` mode. Left out, with
     * a line saying why, where the MCP server is not available ([DemoCapability.MCP_SERVER]).
     */
    val agentWrites: AgentWritesSpec? = null,
    /**
     * Write mode of the AI chat (#2311) of the account the seed runs as - the one the demo is visited
     * with - and the ceiling of the chat channel: `CONFIRM`, so that a change asked for in the chat
     * waits for an approval on its card. Null to leave both as they are.
     */
    val chatWriteMode: String? = null,
    /**
     * Clients of the MCP server authorized by the account the seed runs as (#2314) - what its profile
     * lists under *Authorized clients*, each with a last use. Each one goes through the real OAuth flow,
     * without a browser: a dynamic client registration, the approval through the GraphQL mutation of the
     * consent page, the token exchange with PKCE, and one call of `/mcp` with the access token. The reset
     * revokes the ones the dataset declares - by name - and only those. Left out, with a line saying why,
     * where the authorization server of the MCP server is not available ([DemoCapability.MCP_OAUTH]).
     */
    val mcpClients: List<McpClientSpec> = emptyList(),
)

/**
 * A client of the MCP server, authorized by the account the seed runs as (#2314).
 *
 * @property name Its `client_name`, which the list of the authorized clients shows
 * @property redirectUri Its redirect URI: never called, the seed reading the code from the URI the
 * approval answers - a loopback one, as a client on the machine of the user registers
 */
data class McpClientSpec(
    val name: String,
    val redirectUri: String,
)

/**
 * Writes of an agent through the MCP server (#2305), with its token and in one of its sessions, through
 * the real `/mcp` end point. The seed raises the ceiling of the write modes to `auto`, sets the mode of
 * the agent to `auto` and runs [auto], then sets the mode of the agent and the ceiling to `confirm` and
 * runs [confirm] - which stay pending: the page of the agent actions and its badge show them.
 *
 * @property session The agent - one of [DemoDataset.agents] - and its session
 * @property auto Writes run at once, in the `auto` mode
 * @property confirm Writes left pending, in the `confirm` mode
 */
data class AgentWritesSpec(
    val session: AgentSessionSpec,
    val auto: List<AgentWriteSpec>,
    val confirm: List<AgentWriteSpec>,
)

/**
 * A call of a write tool of the MCP server.
 *
 * @property tool Name of the write tool - `create_build`, `promote_build`...
 * @property arguments Its arguments, as the tool takes them
 */
data class AgentWriteSpec(
    val tool: String,
    val arguments: Map<String, String>,
)

/**
 * A registered agent: an account of kind agent, owned by the account the seed runs as, acting with a
 * token of its own (#2024).
 *
 * @property slug What identifies the agent, as `<slug>[agent]`: 1 to 32 lowercase letters, digits or
 * dashes
 * @property displayName How the agent is shown
 * @property tool The tool behind the agent - Claude Code, Codex...
 */
data class AgentSpec(
    val slug: String,
    val displayName: String,
    val tool: String,
    val description: String,
    val readOnlyToken: Boolean = false,
) {
    /** The identifier of the agent, which is what its signatures carry as their user. */
    val identifier: String get() = "$slug[agent]"
}

/**
 * An agent acting within one of its sessions: the calls go through the token of the agent, with the
 * session headers (#2025), so that whatever is done is signed with the agent as its actor and links to
 * the session.
 *
 * @property agent Slug of the agent, one of [DemoDataset.agents]
 * @property id Opaque identifier of the session, `X-Yontrack-Agent-Session`
 * @property link Link to the session, `X-Yontrack-Agent-Session-Link` - an absolute `https` URL
 */
data class AgentSessionSpec(
    val agent: String,
    val id: String,
    val link: String? = null,
)

/**
 * @property scm The SCM the project's change logs are read from. Only the mock SCM, whose
 * commits the seed writes itself: a real repository would trade a self-contained reset for
 * one depending on credentials and network egress.
 */
/**
 * @property favourite Whether the seeding account marks this project as one of its
 * favourites. A favourite is per user rather than per project, so this says what the demo
 * user sees on the mobile home screen - which is their favourites and nothing else, and so
 * would be blank on a demo that curated none (#1720).
 */
/**
 * @property labels The labels this project carries, named by their [LabelSpec.display] the way
 * an auto promotion names a validation stamp. A label is instance-level, so it is declared once
 * in [DemoDataset.labels] and named here as many times as projects carry it.
 */
/**
 * @property requires What the project needs of the instance beyond what the rest of the demo does.
 * A project whose requirement the instance does not meet is left out of the reset, with a line in
 * the log saying why, rather than failing it: the demo is still worth having without it.
 */
/**
 * @property notGrantedMedals Whether the project enables the medals of the auto-promoted levels a
 * build does not have yet. They are off by default, so that a project without it shows the default.
 */
data class ProjectSpec(
    val name: String,
    val description: String,
    val branches: List<BranchSpec>,
    val scm: ScmSpec? = null,
    val favourite: Boolean = false,
    val labels: List<String> = emptyList(),
    val requires: List<DemoCapability> = emptyList(),
    val notGrantedMedals: Boolean = false,
    /**
     * Project roles granted to account groups of [DemoDataset.groups], which the project permissions
     * page shows. Roles add up: a group listed with two roles holds both.
     */
    val groupRoles: List<ProjectGroupRolesSpec> = emptyList(),
)

/**
 * An account group of the instance - see [DemoDataset.groups].
 *
 * @property name Name of the group, unique on the instance, which is how the seed finds it again
 * @property description Used only when the seed creates the group
 */
data class AccountGroupSpec(
    val name: String,
    val description: String,
)

/**
 * Project roles granted to an account group on a project - see [ProjectSpec.groupRoles].
 *
 * @property group Name of a group of [DemoDataset.groups]
 * @property roles The roles the group holds on the project, which add up
 */
data class ProjectGroupRolesSpec(
    val group: String,
    val roles: List<DemoProjectRole>,
)

/**
 * The project roles the demo grants, by their ID on the server. Only the ones the dataset uses: a role
 * is named here once, so that a typo is a compile error rather than a refusal after the reset.
 */
enum class DemoProjectRole(val id: String) {
    PARTICIPANT("PARTICIPANT"),

    /** Contributed by the auto-versioning extension (#2166). */
    AUTO_VERSIONING_CONTROLLER("AUTO_VERSIONING_CONTROLLER"),
}

/**
 * What a part of the dataset needs of the instance and the instance may not offer - each checked
 * before the reset, by [DemoTarget.unavailable].
 *
 * Unlike the mock SCM or a licensed feature the rest of the demo is built on, a missing capability
 * does not stop the reset: the part needing it is skipped, and the log says so.
 */
enum class DemoCapability(val display: String) {
    /** The licensed feature of the audit trail, without which no build has a trail. */
    AUDIT_TRAIL("the audit trail"),

    /**
     * Evidence: the audit trail licensed, its storage reachable, and its REST API reachable from
     * the seed - an evidence is uploaded as `multipart/form-data`, which GraphQL does not take.
     */
    EVIDENCE("evidence"),

    /**
     * The demonstration tampering switch, `ontrack.extension.audit-trail.demo-tampering.enabled`,
     * and the REST API of the audit trail reachable from the seed, which is where it rewrites an
     * entry.
     */
    TRAIL_TAMPERING("trail tampering"),

    /**
     * The MCP server of the instance (#2305): `ontrack.config.extension.mcp.enabled`
     * (`ONTRACK_CONFIG_EXTENSION_MCP_ENABLED`) and the licensed feature `extension.ai`, which the
     * writes of an agent go through - see [DemoDataset.agentWrites].
     */
    MCP_SERVER("the MCP server"),

    /**
     * The authorization server of the MCP server (#2314): the MCP server, and its OAuth end points -
     * `/.well-known/oauth-authorization-server` and `/oauth/register`, `/oauth/token`, `/oauth/revoke` -
     * routed to the backend, with the dynamic client registration on
     * (`ontrack.config.extension.mcp.oauth.dcr.enabled`). The authorized clients of the seeding account
     * are registered through it - see [DemoDataset.mcpClients].
     */
    MCP_OAUTH("the authorization server of the MCP server"),
}

/**
 * A project label: a coloured tag put on any number of projects.
 *
 * @property category Category of the label, optional. Two categories read better than one on the
 * demo: a chip shows `category:name` and the reader can see what a category is for.
 * @property name Name of the label, unique within its category.
 * @property description Shown as the chip's tooltip and on the label page.
 * @property color Background colour of the chip, in the `#RRGGBB` format. Yontrack computes the
 * foreground colour from it.
 */
data class LabelSpec(
    val category: String?,
    val name: String,
    val description: String,
    val color: String,
) {
    /**
     * How Yontrack displays the label, and how the dataset names it: `category:name`, or just
     * `name` for a label with no category.
     */
    val display: String
        get() = category?.let { "$it:$name" } ?: name
}

/**
 * A commit of a mock SCM repository.
 *
 * @property message The FULL message: the subject on its first line, and, after a blank line, a
 * body and trailers - `Co-Authored-By`, `Claude-Session`... - which are what the change log reads
 * its assistants from, and the assisted change of the build is computed from (#2020, #2028).
 * @property author Who wrote it. Required, so that no commit of the demo reads `unknown`, the
 * author the mock SCM gives a commit it was told nothing about (#2136).
 */
data class CommitSpec(
    val message: String,
    val author: DemoPerson,
)

/**
 * A fictional person of the demo, on the `example.com` domain reserved for such examples.
 *
 * Always a person: the server reads the author of a commit to recognise assistants, so a bot or an
 * agent as an author would change the assisted reading of a build. An assistant is a co-author.
 */
data class DemoPerson(
    val name: String,
    val email: String,
)

/**
 * A mock SCM repository behind a project.
 *
 * @property repository Name of the repository, unique on the instance. The seed empties it
 * before it registers anything: the mock SCM holds its repositories on the server, where
 * they outlive the projects the reset deletes.
 * @property issues Issues of the repository's issue service. Registered before any commit,
 * because the mock SCM links a commit to an issue as the commit comes in.
 * @property branchingModel Branching model of the project, as its property gives it: the category
 * of branch to the regular expression its SCM branches match. A project on the mock SCM has a branch
 * model only when it has one, and its branches whose SCM branch matches none of them are outside of
 * it. Empty for no branch model: every branch counts.
 */
data class ScmSpec(
    val repository: String,
    val issues: List<IssueSpec> = emptyList(),
    val branchingModel: Map<String, String> = emptyMap(),
)

/**
 * @property key Issue key, of the `ABC-123` shape the mock issue service recognises in a
 * commit message.
 * @property type What a change log groups its issues by.
 */
data class IssueSpec(
    val key: String,
    val summary: String,
    val type: String? = null,
)

/**
 * @property scmBranch The branch of the project's SCM repository this branch follows.
 * @property favourite Whether the seeding account marks this branch as one of its
 * favourites, as [ProjectSpec.favourite] does for a project.
 */
data class BranchSpec(
    val name: String,
    val description: String,
    val scmBranch: String? = null,
    val favourite: Boolean = false,
    val promotionLevels: List<PromotionLevelSpec> = emptyList(),
    val validationStamps: List<ValidationStampSpec> = emptyList(),
    val builds: List<BuildSpec> = emptyList(),
    val buildFilters: List<BuildFilterSpec> = emptyList(),
)

/**
 * A standard build filter saved on a branch and shared with all users - what the branch page offers
 * in its build filter menu and in the "Changes since" menu of a selected build (#2281).
 *
 * @property data Criteria of the filter, as the fields of a standard build filter
 */
data class BuildFilterSpec(
    val name: String,
    val data: Map<String, Any?>,
)

/**
 * @property autoPromotion What grants this promotion by itself, when anything does. It is what the
 * delivery map reads to draw its *unlocks* edges, and the only thing that puts a validation stamp on
 * the map at all.
 * @property dependsOn Promotion levels of the same branch this one cannot be reached before, named
 * as the `PromotionDependenciesPropertyType` property names them. It constrains; it does not act,
 * which is why it is a separate field from [autoPromotion] rather than a corner of it.
 * @property requiresPreviousPromotion Whether this promotion cannot be granted before the level
 * immediately below it in the branch's order. It names nothing, because the condition names nothing:
 * the `PreviousPromotionConditionPropertyType` property is a bare boolean and the server reads the
 * predecessor off the branch's own order. Set on the promotion level here rather than on the branch
 * or the project, which is where the demo would otherwise put a chain on every ladder it has.
 * @property agentsAdmitted Whether an agent may promote to this level - the *Agents admitted* property
 * (#2026). A build an agent created is promoted by the agent on such a level, and by a person on any
 * other: an agent asks, a person approves.
 * @property assistedBuildsRequire Validation stamps of the branch an assisted build must have passed
 * before it is promoted to this level - the *Assisted builds require* property (#2029), licensed. The
 * server fails closed: a build whose assisted change is not known yet counts as assisted, which is
 * why the seed waits for it before promoting to such a level.
 * @property httpCalls Subscriptions of the level to the `http` channel (#2156): every promotion to it
 * calls an API, and waits for what the call started to finish. The seed waits for every call the
 * promotions of the dataset make, and stops when one does not succeed.
 */
data class PromotionLevelSpec(
    val name: String,
    val description: String,
    val workflow: WorkflowSpec? = null,
    val autoPromotion: AutoPromotionSpec? = null,
    val dependsOn: List<String> = emptyList(),
    val requiresPreviousPromotion: Boolean = false,
    val agentsAdmitted: Boolean = false,
    val assistedBuildsRequire: List<String> = emptyList(),
    val httpCalls: List<HttpCallSpec> = emptyList(),
)

/**
 * Auto promotion of one promotion level: the build reaching everything named here is promoted, with
 * nobody having to do it.
 *
 * Everything is named rather than referenced, as the dataset names everything else. The property
 * itself is written with entity *ids*, and resolving the names is `KdslDemoTarget`'s job.
 *
 * @property validationStamps Stamps named explicitly, each drawn as its own checkpoint on the
 * delivery map.
 * @property promotionLevels Promotion levels which grant this one.
 * @property include Regular expression selecting stamps by name, whole-string as the server matches
 * it. Stamps selected this way collapse into one *aggregate* checkpoint labelled with the pattern.
 * @property exclude Regular expression removing stamps from what [include] selected. No dataset uses
 * it yet, and it is here rather than left out because `autoPromotionSelectsStamp` has to repeat the
 * server's selection rule in full: a reading which ignored `exclude` would answer wrongly the first
 * time anything set it, and would do so silently.
 */
data class AutoPromotionSpec(
    val validationStamps: List<String> = emptyList(),
    val promotionLevels: List<String> = emptyList(),
    val include: String = "",
    val exclude: String = "",
)

/**
 * A workflow run on every promotion run created on the promotion level it is attached to.
 *
 * A build is promoted to such a level once every deployment of the dataset has run, oldest build
 * first, and the seed waits for the workflow to finish before it goes on: its nodes may deploy and
 * promote, and a reset racing them would not be reproducible. The promotions of the build after that
 * level are made once the workflow has finished, and a level the workflow promotes to is granted by
 * the workflow alone.
 *
 * @property yaml The workflow definition, in the format `ontrack.workflows.saveYamlWorkflow` accepts.
 * @property expected How the workflow ends on every build promoted to its level. The seed stops when
 * it ends otherwise: a demo whose canary verification passed when it was meant to fail tells the
 * wrong story, and so does one whose deployment failed before reaching the gate it demonstrates.
 */
data class WorkflowSpec(
    val yaml: String,
    val expected: WorkflowOutcome = WorkflowOutcome.SUCCESS,
) {

    /** The nodes of the workflow, read off [yaml]. */
    val nodes: List<WorkflowNodeSpec> by lazy {
        Yaml().read(yaml).first().path("nodes").toList().map { node ->
            WorkflowNodeSpec(
                id = node.getRequiredTextField("id"),
                executorId = node.getRequiredTextField("executorId"),
                parents = node.path("parents").toList().map { it.getRequiredTextField("id") },
                data = node.path("data"),
            )
        }
    }

    /** IDs of the node executors the workflow runs, which the instance must have enabled. */
    val executorIds: Set<String> get() = nodes.map { it.executorId }.toSet()

    /** Notification channels the `notification` nodes of the workflow send to. */
    val notificationChannels: Set<String>
        get() = nodes.mapNotNull { it.notificationChannel }.toSet()

    /** Promotion levels the workflow promotes the build to, through `yontrack-promotion` nodes. */
    val promotions: Set<String>
        get() = nodes.filter { it.notificationChannel == YONTRACK_PROMOTION_CHANNEL }
            .mapNotNull { it.data.path("channelConfig").getTextField("promotion") }
            .toSet()

    /** Environments and qualifiers of the slots the workflow deploys to. */
    val deploymentSlots: Set<Pair<String, String>>
        get() = nodes.filter { it.executorId == SLOT_PIPELINE_CREATION_EXECUTOR }
            .map { it.data.getTextField("environment").orEmpty() to it.data.getTextField("qualifier").orEmpty() }
            .toSet()

    companion object {
        const val NOTIFICATION_EXECUTOR = "notification"
        const val SLOT_PIPELINE_CREATION_EXECUTOR = "slot-pipeline-creation"
        const val YONTRACK_PROMOTION_CHANNEL = "yontrack-promotion"
        const val YONTRACK_DEPENDENCIES_PROMOTION_CHANNEL = "yontrack-dependencies-promotion"
    }
}

/**
 * A node of a [WorkflowSpec].
 *
 * @property parents IDs of the nodes which must have succeeded for this one to run
 * @property data Configuration of the node, whose shape is its executor's own
 */
data class WorkflowNodeSpec(
    val id: String,
    val executorId: String,
    val parents: List<String>,
    val data: JsonNode,
) {
    /** The channel of a `notification` node, `null` for any other. */
    val notificationChannel: String?
        get() = data.getTextField("channel")?.takeIf {
            executorId == WorkflowSpec.NOTIFICATION_EXECUTOR && it.isNotBlank()
        }
}

/**
 * An HTTP configuration on the instance's own mock deployment API, without authentication (#2156).
 *
 * The base URL is not part of the dataset: it is where the backend reaches itself, which only the
 * instance knows - see [DemoTarget.checkHttpMockAvailable]. The URL the seed is pointed at is no
 * answer: on a deployed instance, it is an ingress routing `/graphql` and `/hook` to the backend and
 * everything else to the UI, and the backend may not even reach it.
 */
data class HttpConfigurationSpec(
    val name: String,
)

/**
 * A subscription to the `http` channel, on a promotion level: the call every promotion to the level
 * makes, under an [HTTP configuration][HttpConfigurationSpec].
 *
 * @property name Name of the subscription
 * @property config Name of the HTTP configuration, which the dataset declares
 * @property method `GET`, `POST` or `PUT`
 * @property path Path under the base URL of the configuration, templated
 * @property body JSON body, `POST` and `PUT` only, whose string leaves are templated
 * @property statusUrl CEL expression giving the URL to poll, on the initial response
 * @property successCondition CEL condition of a successful call, evaluated on every response
 * @property failureCondition CEL condition of a failed call
 * @property intervalSeconds Time between two polls, 5 at least
 * @property timeoutSeconds Time the call is waited for
 */
data class HttpCallSpec(
    val name: String,
    val config: String,
    val method: String,
    val path: String,
    val body: JsonNode? = null,
    val statusUrl: String? = null,
    val successCondition: String? = null,
    val failureCondition: String? = null,
    val intervalSeconds: Int = MIN_INTERVAL_SECONDS,
    val timeoutSeconds: Int = 60,
) {
    companion object {
        /** The verbs of the `http` channel. */
        val METHODS = setOf("GET", "POST", "PUT")

        /** The shortest interval between two polls the `http` channel accepts. */
        const val MIN_INTERVAL_SECONDS = 5
    }
}

/**
 * How the call of an `http` subscription ended, as its notification record tells it.
 *
 * @property succeeded Whether the record is OK
 * @property attempts Number of requests made, the initial one included
 * @property message What the record says of a failed call
 */
data class HttpCallRun(
    val succeeded: Boolean,
    val attempts: Int,
    val message: String?,
)

/** How a workflow ended: all of its nodes succeeded, or one of them failed. */
enum class WorkflowOutcome {
    SUCCESS,
    ERROR,
}

/**
 * A finished run of a workflow.
 *
 * @property errors The nodes which failed, each as `<node>: <error>`
 */
data class WorkflowRun(
    val outcome: WorkflowOutcome,
    val errors: List<String>,
)

/**
 * @property findings Thresholds of a `security-findings` stamp, whose runs are posted as the
 * reports of security scans - see [BuildSpec.scans] - rather than with a status: the server
 * computes the status from the findings. `null` for an ordinary stamp.
 * @property tests Whether this is a `tests` stamp - of the test summary data type - whose runs are
 * posted with the counts of the tests, [BuildSpec.tests], rather than with a status: any failed test
 * makes a failed run. It is what the test readings of the delivery scorecard read.
 * @property chml CHML thresholds of the stamp, when it carries this data type: what the stamp *says* -
 * its configuration and, through [CHMLSpec.warningPassesAutoPromotion], how the auto promotion reads
 * it - and what its runs are measured against, when they declare their counts in [ValidationSpec.data].
 */
/**
 * @property deleted Whether the stamp is deleted once the whole dataset is seeded. Its runs go with
 * it, and every build carrying one records it in its trail as `validation.deleted`, with the reason
 * `cascade/validation-stamp-deleted` - which is the only reason to declare a stamp only to delete it.
 * @property nonAgentEvidence Whether the runs of the stamp must come from a person - *Evidence from
 * non-agents only* (#2030), licensed. On a build an agent created, a run of such a stamp is recorded by
 * the account the seed runs as.
 * @property onPromotion Whether this is a validation on promotion stamp (#2101), and which linked
 * build's promotion grants it. Its runs are never declared by a build: the server creates them when a
 * build linked by [BuildSpec.links] reaches the promotion, or when the link is created to a build which
 * already has it.
 */
data class ValidationStampSpec(
    val name: String,
    val description: String,
    val findings: FindingsThresholdsSpec? = null,
    val tests: Boolean = false,
    val chml: CHMLSpec? = null,
    val deleted: Boolean = false,
    val nonAgentEvidence: Boolean = false,
    val onPromotion: OnPromotionSpec? = null,
    /**
     * Cron of the expected runs of the stamp, for a validation running again and again against the
     * same build, like a soak test (#2278) - see [BuildSpec.repeatedRuns]
     */
    val schedule: String? = null,
    /**
     * With [schedule], the stamp only runs in a scheduled job, on the latest build of the branch, like a
     * nightly job (#2284), rather than again and again on the same build
     */
    val scheduleOnLatestBuild: Boolean = false,
    /**
     * Time zone of [schedule], UTC when `null`
     */
    val scheduleTimeZone: String? = null,
    /**
     * How to trigger the scheduled job by hand (#2284)
     */
    val scheduleTriggerText: String? = null,
    /**
     * Explicit timeout of the stamp in minutes (#2292): a validation which has not reported after it is
     * stuck, whatever its history
     */
    val timeoutMinutes: Int? = null,
    /**
     * Mail address the stamp alerts by mail when one of its validations is stuck (#2293), through a
     * subscription to the `validation_stuck` event - none when `null`
     */
    val stuckAlertMail: String? = null,
    /**
     * Any other data type of the stamp (#2279), with its config - for the types which have no spec
     * of their own. Its runs declare their data in [ValidationSpec.data].
     */
    val dataType: DataTypeSpec? = null,
)

/**
 * A validation data type of a stamp, by the FQCN of its class, with its configuration in the shape of
 * its form - which is what `createValidationStampById` parses.
 *
 * @property config Configuration, `null` for a type which takes none (metrics, text)
 */
data class DataTypeSpec(
    val id: String,
    val config: Map<String, Any?>? = null,
)

/**
 * Configuration of a validation on promotion stamp, as `OnPromotionValidationConfig` holds it on the
 * server: the build linked to the validated one, in [project] and with [qualifier], reaching
 * [promotion].
 */
data class OnPromotionSpec(
    val project: String,
    val promotion: String,
    val qualifier: String = "",
)

/**
 * Thresholds of a `security-findings` stamp, which are CHML's: a warning and a failure, each a
 * count of findings at a level or above. Accepted findings never count, and neither does
 * [FindingSeverity.UNKNOWN].
 */
data class FindingsThresholdsSpec(
    val warningLevel: FindingSeverity = FindingSeverity.HIGH,
    val warningValue: Int = 1,
    val failedLevel: FindingSeverity = FindingSeverity.CRITICAL,
    val failedValue: Int = 1,
)

/**
 * Configuration of a CHML validation stamp, as `CHMLValidationDataTypeConfig` holds it on the server.
 *
 * @property warningPassesAutoPromotion Whether a run in `WARNING` counts as passed for the auto
 * promotion, and only for it (#1943).
 */
data class CHMLSpec(
    val failedLevel: CHML,
    val failedValue: Int,
    val warningLevel: CHML,
    val warningValue: Int,
    val warningPassesAutoPromotion: Boolean = false,
)

/** FQCN of the CHML validation data type. */
const val CHML_DATA_TYPE_ID = "net.nemerosa.ontrack.extension.general.validation.CHMLValidationDataType"

/**
 * CHML severity levels, as `CHML` on the server side.
 */
enum class CHML {
    CRITICAL,
    HIGH,
    MEDIUM,
    LOW,
}

/**
 * @property name Build name — the opaque run identity, as in a real pipeline.
 * @property release Version carried by the build, set as its release property, which is
 * what Yontrack shows as the build display name.
 * @property links Builds this build uses, resolved after every project exists.
 * @property commits Commits, oldest first, registered on the branch's SCM branch when the build
 * is created. The last one is the commit the build was built from; the ones before it are the
 * work that went into it, and are what the change log with the previous build shows.
 * @property scans Security scans of the build, each posted through `validateBuildWithFindings`
 * as the report of the scan, on a `security-findings` stamp. They take their rungs on the build's
 * ladder after its [validations] and its [tests], and before its promotions.
 * @property tests Runs of `tests` stamps, in order, each with the counts of its tests. Two runs of
 * the same stamp, failed then passed, are what a flaky build is. They take their rungs on the
 * build's ladder after its [validations].
 * @property token Name of the API token the build is created through, and its story written - the
 * properties, validations, evidence, promotions and links a CI pipeline posts. It is what the trail
 * of the build shows as the actor of those entries, `token:<name>`. The seed generates the token for
 * the account it runs as, and revokes it at the end of the reset: it is an administrator's.
 * @property tampering An entry of the trail of the build rewritten once everything is seeded, so
 * that its verification breaks there. Only on a project requiring [DemoCapability.TRAIL_TAMPERING].
 * @property agent The agent the build is created by, and its story written as far as the agent policy
 * lets it: its properties, its validations - except on a stamp taking evidence from non-agents only,
 * [ValidationStampSpec.nonAgentEvidence] - its links, and its promotions to the levels which admit
 * agents, [PromotionLevelSpec.agentsAdmitted]. A person - the account the seed runs as - does the
 * rest, and backdates the build, which an agent may not. Not with [token].
 */
data class BuildSpec(
    val name: String,
    val description: String,
    val creation: BuildCreation,
    val release: String? = null,
    val promotionLevels: List<String> = emptyList(),
    val validations: List<ValidationSpec> = emptyList(),
    val links: List<BuildRef> = emptyList(),
    val commits: List<CommitSpec> = emptyList(),
    val scans: List<ScanSpec> = emptyList(),
    val tests: List<TestRunSpec> = emptyList(),
    val repeatedRuns: List<RepeatedRunsSpec> = emptyList(),
    val token: String? = null,
    val tampering: TamperingSpec? = null,
    val agent: AgentSessionSpec? = null,
    val starts: List<ValidationStartSpec> = emptyList(),
)

/**
 * A validation of a build reported as started by its pipeline (#2291), after the runs of the build: a
 * start without any run of its stamp on the build is running, a start after its run is a re-run.
 *
 * @property validationStamp Stamp being started
 * @property ago How long before the reset it started - after the runs of the build
 * @property url Link to the pipeline run
 */
data class ValidationStartSpec(
    val validationStamp: String,
    val ago: java.time.Duration,
    val url: String? = null,
)

/**
 * The rewrite of one entry of the trail of a build, through the demonstration tampering endpoint:
 * the fields of [payload] replace those of the payload of the entry, and its hash is left as it
 * was, so that the verification of the trail breaks at [seq].
 *
 * @property seq Position of the entry in the trail, from 1
 * @property type Type of the entry the dataset expects at [seq], like `validation.run`: the seed
 * refuses to rewrite another one, since the entries are numbered by the server and a change of the
 * seed's order would otherwise tamper with something the demo does not describe
 * @property payload Fields replacing those of the payload of the entry
 */
data class TamperingSpec(
    val seq: Int,
    val type: String,
    val payload: Map<String, Any>,
)

/**
 * A run of a `tests` stamp, with the counts of its tests. The server computes its status: failed as
 * soon as one test failed, passed otherwise.
 */
data class TestRunSpec(
    val validationStamp: String,
    val passed: Int,
    val skipped: Int = 0,
    val failed: Int = 0,
    val description: String = "",
)

/**
 * When a build was created.
 */
sealed interface BuildCreation {

    fun resolve(now: LocalDateTime): LocalDateTime

    /**
     * Relative to the run, so that the curated dataset reads as recent work however long
     * ago it was written.
     *
     * Never in the future, which `DaysAgo(0)` otherwise is for every reset before its [hour]: the
     * hour is a time of day rather than an offset, and a demo built at 09:00 by a reset which ran
     * at 08:30 reads as a defect in Yontrack rather than in the dataset.
     */
    data class DaysAgo(val days: Long, val hour: Int = 9, val minute: Int = 0) : BuildCreation {
        override fun resolve(now: LocalDateTime): LocalDateTime =
            minOf(
                now.minusDays(days).withHour(hour).withMinute(minute).withSecond(0).withNano(0),
                now,
            )
    }

    /**
     * Relative to the run in HOURS, for the newest build of a branch.
     *
     * [DaysAgo] pins a time of day, which is a time of day in the zone the reset runs in and not in
     * the reader's - so `DaysAgo(0)` is an hour or two into the future for half the world, and the
     * promotion rungs stacked on top of it more so. An offset in hours means the same thing to
     * everyone, and leaves the newest build room for its own promotions.
     */
    data class HoursAgo(val hours: Long) : BuildCreation {
        override fun resolve(now: LocalDateTime): LocalDateTime = now.minusHours(hours)
    }

    /**
     * An absolute instant, for a build mirroring something that really happened at a time
     * of its own — a commit.
     */
    data class At(val time: LocalDateTime) : BuildCreation {
        override fun resolve(now: LocalDateTime): LocalDateTime = time
    }
}

/**
 * @property evidence Files attached to the run as its evidence, in order, through the token of the
 * build when it has one. Skipped, with a line in the log, on an instance which cannot take evidence.
 * @property statusChanges Statuses the run is given after it is created, in order, by the account
 * the seed runs as - a person looking at the run, not the pipeline which posted it.
 */
/**
 * Runs of one stamp repeated against the same build, like a soak test running every quarter of an
 * hour (#2278): one run per status, [interval] apart, oldest first, the last one shortly before the
 * reset. Seeded after the rest of the build, so that they do not stretch its ladder.
 *
 * @property interval Time between two runs, squeezed when the build is too young for all of them
 */
data class RepeatedRunsSpec(
    val validationStamp: String,
    val interval: java.time.Duration,
    val statuses: List<ValidationStatus>,
    val description: String = "",
)

data class ValidationSpec(
    val validationStamp: String,
    val status: ValidationStatus,
    val description: String = "",
    val evidence: List<EvidenceSpec> = emptyList(),
    val statusChanges: List<StatusChangeSpec> = emptyList(),
    /**
     * Data of the run (#2279), in the shape of the form of the data type of the stamp - a CHML one,
     * or [ValidationStampSpec.dataType]. The status is still the declared one: it must be the one the
     * stamp computes from the data.
     */
    val data: Map<String, Any?>? = null,
)

/**
 * A new status given to a validation run.
 *
 * @property description Why - the comment shown beside the status
 */
data class StatusChangeSpec(
    val status: ValidationStatus,
    val description: String,
)

/**
 * A file attached to a validation run as its evidence.
 *
 * @property fileName Name of the file, as the evidence shows it
 * @property mediaType Media type declared on upload. The server decides how to serve it: a PDF, a
 * JSON document, plain text or an image may be shown inline, HTML is always downloaded.
 * @property resource Name of the file holding the content, in the `demo/evidence` resources of this
 * module - small, generated or written by hand, and identical on every run, so that the digests the
 * trail records are the same from one reset to the next
 * @property sourceTool Tool which produced the evidence, as a CI would claim it
 * @property sourceVersion Version of that tool
 * @property sourceUrl Where the evidence was produced
 * @property deleted Whether the evidence is deleted after it is attached, by the account the seed
 * runs as: it is kept, marked as deleted, and its deletion is recorded in the trail
 */
data class EvidenceSpec(
    val fileName: String,
    val mediaType: String,
    val resource: String,
    val sourceTool: String? = null,
    val sourceVersion: String? = null,
    val sourceUrl: String? = null,
    val deleted: Boolean = false,
)

/**
 * A security scan of a build, posted as a report through the API like any CI would post one.
 *
 * The dataset says what the scan found, not how a scanner would write it: [format] picks the
 * report [FindingsReports] renders from [findings], so the same findings can be sent in the
 * neutral format or in SARIF.
 *
 * @property validationStamp A `security-findings` stamp of the branch
 * @property format Format of the report
 * @property kind What was scanned
 * @property scanner Name of the scanner, as the findings are keyed by it
 * @property findings What the scan reported. A finding absent from the scan is one it no longer
 * reports - which is how a finding gets resolved.
 * @property component Component of the project the scan covered, like `frontend`, passed as the
 * `component` argument of `validateBuildWithFindings` as a CI job would (#2302). `null` for an
 * untagged scan, which most are: the component is an attribute of the scan, never of the identity
 * of a finding.
 */
data class ScanSpec(
    val validationStamp: String,
    val format: ScanFormat,
    val kind: ScanKind,
    val scanner: String,
    val findings: List<FindingSpec>,
    val description: String = "",
    val component: String? = null,
)

/**
 * Formats of report the dataset renders.
 */
enum class ScanFormat {
    /** The neutral format of Yontrack, which needs no licence. */
    FINDINGS,

    /**
     * SARIF 2.1, a native format: the instance needs the licensed feature "Native scanner
     * formats". SARIF has no field for the expiry of an acceptance.
     */
    SARIF,
}

/**
 * Kinds of scan, `FindingKind` on the server side.
 */
enum class ScanKind {
    IMAGE,
    CODE,
    SECRETS,
    DAST,
    DEPENDENCIES,
    OTHER,
}

/**
 * Severities of a finding, `FindingSeverity` on the server side, the most severe first.
 */
enum class FindingSeverity {
    CRITICAL,
    HIGH,
    MEDIUM,
    LOW,
    UNKNOWN,
}

/**
 * One finding as a scan reports it.
 *
 * @property externalId Identifier given by the scanner: a CVE, a rule ID. What the search finds.
 * @property location Where the finding is: a purl for a dependency, a path for code. Never a
 * version - the one reported goes in [installedVersion].
 * @property acceptance Decision that the finding is tolerated, as the scanner-side file records it
 */
data class FindingSpec(
    val externalId: String,
    val location: String,
    val severity: FindingSeverity,
    val title: String,
    val url: String? = null,
    val installedVersion: String? = null,
    val fixedVersion: String? = null,
    val acceptance: AcceptanceSpec? = null,
)

/**
 * An acceptance of a finding, recorded outside Yontrack and read by it.
 *
 * @property source Where the decision is recorded
 * @property expiresInDays Days from the reset the acceptance holds for, or `null` for one without
 * expiry. Relative to the run, like a build's creation time, so that the demo never shows an
 * acceptance which lapsed only because the dataset got old - and an acceptance cannot be told to
 * have lapsed from the dataset alone.
 */
data class AcceptanceSpec(
    val statement: String,
    val source: String,
    val expiresInDays: Long? = null,
)

/**
 * Points at a build of another project, by name.
 *
 * @property qualifier Qualifier of the link, when this reference is a [link][BuildSpec.links] of a
 * build. It says nothing about the build itself, see [target].
 */
data class BuildRef(
    val project: String,
    val branch: String,
    val build: String,
    val qualifier: String = "",
) {
    /** The build pointed at, whatever the qualifier of the link leading to it. */
    val target: BuildRef get() = copy(qualifier = "")
}

data class EnvironmentSpec(
    val name: String,
    val order: Int,
    val description: String,
    val tags: List<String> = emptyList(),
    val slots: List<SlotSpec> = emptyList(),
)

/**
 * @property admissionRules What has to be true of a build before it can be deployed here.
 * They are also what the delivery map reads to join a slot to the rest of the map: without
 * one, a slot is drawn unconnected.
 * @property qualifier Which of a project's parallel deployments this slot is. The empty string
 * is the default one and is what a project with a single deployment per environment uses; a
 * named one - `canary` - is a second slot of the same project in the same environment, with a
 * graph, a history and a set of rules of its own. It is what makes the matrix nest rows.
 * @property agentsAdmitted Whether an agent may start, and finish, a deployment on this slot (#2026).
 * A manual admission rule is never answered by an agent, admitted or not.
 */
data class SlotSpec(
    val project: String,
    val description: String,
    val qualifier: String = "",
    val admissionRules: List<SlotAdmissionRuleSpec> = emptyList(),
    val workflows: List<SlotWorkflowSpec> = emptyList(),
    val agentsAdmitted: Boolean = false,
)

/**
 * A workflow run at one of the three moments of a deployment on a slot.
 *
 * The trigger is what the delivery map reads to decide which way the slot's line runs:
 * `CANDIDATE` and `RUNNING` are hard gates and are drawn as *requires* into the slot, while
 * `DONE` runs once the deployment is over and is drawn as *emits* out of it.
 *
 * @property trigger `CANDIDATE`, `RUNNING` or `DONE`
 * @property yaml The workflow definition, in the format `ontrack.workflows.saveYamlWorkflow` accepts.
 */
data class SlotWorkflowSpec(
    val trigger: String,
    val yaml: String,
)

/**
 * One deployment of a build on a slot, run as far as [stopAt] says.
 *
 * The slot is named by its environment and by the project of the build, which is enough
 * while the demo gives a project at most one slot per environment.
 *
 * @property stopAt How far the deployment is taken. [DeploymentStop.DONE] by default, which
 * is what makes a slot show a deployed build rather than one waiting for something to happen
 * to it.
 * @property at When the deployment starts, relative to the reset like a build's creation - and never
 * before the creation of its build. `null` for a deployment happening at the reset, which is what the
 * server stamps it with. The steps which follow the start are dated by the seed, a few minutes apart.
 *
 * The server refuses a pipeline starting before the latest start of its slot, so the deployments of
 * one slot are dated in the order they are declared, and a dated one never follows one at the reset.
 * @property message Why a [DeploymentStop.FAILED] deployment failed, or why a
 * [DeploymentStop.CANCELLED] one was cancelled.
 * @property overrides Admission rules overridden before the deployment starts. An overridden rule
 * is not asked whether it admits the build - that is what overriding it means.
 * @property agent The agent running the deployment, on a slot which
 * [admits agents][SlotSpec.agentsAdmitted]. A deployment an agent starts and a manual rule stops is
 * left as a candidate, waiting for a person: an agent asks, a person approves.
 * @property afterPromotionWorkflows Whether the deployment runs after the [promotion
 * workflows][WorkflowSpec] rather than before them, because an admission rule of its slot reads what
 * one of them deployed. In declaration order with the others of the same kind.
 */
data class DeploymentSpec(
    val environment: String,
    val build: BuildRef,
    val stopAt: DeploymentStop = DeploymentStop.DONE,
    val qualifier: String = "",
    val at: BuildCreation? = null,
    val message: String? = null,
    val overrides: List<RuleOverrideSpec> = emptyList(),
    val agent: AgentSessionSpec? = null,
    val afterPromotionWorkflows: Boolean = false,
)

/**
 * An admission rule of the slot overridden for one deployment, before it starts: the rule stops
 * blocking it, and the override is recorded with its message.
 *
 * @property rule Name of the admission rule, as the slot configures it
 * @property message Why it is overridden
 */
data class RuleOverrideSpec(
    val rule: String,
    val message: String,
)

/**
 * How far [DemoSlot.deploy] takes a deployment.
 *
 * The demo needs both: a slot is only *holding* a build once its deployment is [DONE], and a
 * deployment is only completable or cancellable while it is [RUNNING]. A dataset with nothing
 * but finished deployments cannot demonstrate the mobile UI's Complete and Cancel at all,
 * because there is no deployment in a state where either is possible (#1736).
 */
enum class DeploymentStop {
    /**
     * Created and left as a candidate: the deployment has not started, and the slot's admission
     * rules are what say why. This is the only stop under which the dataset may name a build the
     * rules refuse - that is the point of it (#1792), and both [validate] and the in-memory target
     * relax their checks accordingly.
     */
    CANDIDATE,

    /**
     * Started and left running: the deployment is on its way, and completing or cancelling it
     * is something a person can still do.
     */
    RUNNING,

    /** Run all the way through, so the slot holds the build. */
    DONE,

    /**
     * Started, then failed: the deployment ran and did not succeed. Terminal - the slot keeps holding
     * what it held before, and it is what the scorecard's success rate and time to restore of an
     * environment read.
     */
    FAILED,

    /**
     * Created, then cancelled before it started: the scorecard leaves it out of every reading, which
     * is the point of having one. Never started, so like [CANDIDATE] the slot's rules are not asked.
     */
    CANCELLED,
}

/**
 * One configured admission rule of a slot.
 *
 * @property name Unique within the slot; letters, digits and dashes only, starting with a
 * letter.
 * @property ruleId ID of the rule as the backend declares it - `promotion`, `environment`,
 * `branchPattern`.
 * @property config Configuration of the rule, whose shape is that rule's own.
 */
data class SlotAdmissionRuleSpec(
    val name: String,
    val ruleId: String,
    val config: Map<String, Any>,
)

/**
 * Validation statuses the dataset uses. Yontrack knows more — `DEFECTIVE`, `INTERRUPTED`
 * and the rest; adding one here is how the dataset gets to use it.
 */
enum class ValidationStatus {
    PASSED,
    FAILED,
    WARNING,

    /**
     * A failure somebody fixed, and a passed status - the one a FAILED run can be moved to and pass:
     * Yontrack does not allow FAILED to PASSED. Never the status a run is created with, only one it
     * is given afterwards - see [ValidationSpec.statusChanges].
     */
    FIXED,
}

/**
 * An estate of the delivery scorecard: the projects carrying all of [labels], read up to [marker] and
 * judged against the targets of [readings].
 *
 * @property labels Labels selecting the projects, named by their [LabelSpec.display]. A project must
 * carry all of them.
 * @property marker What the delivery readings are read up to, `null` for the default marker.
 * @property readings Window override and target per reading. A reading absent here is still shown,
 * over the settings window, and judged against nothing.
 * @property security What the estate expects of the security scans of its projects, which is what its
 * security readings are judged by: the kinds of scan which make a project covered, and the remediation
 * targets its overdue findings are counted against.
 */
data class EstateSpec(
    val name: String,
    val description: String,
    val labels: List<String>,
    val marker: EstateMarkerSpec? = null,
    val readings: List<EstateReadingSpec> = emptyList(),
    val security: EstateSecuritySpec = EstateSecuritySpec(),
)

/**
 * What an estate expects of the security scans of its projects - `EstateSecurity` on the server side.
 *
 * @property expectedKinds Kinds of scan every project must have run, each fresher than [freshnessDays],
 * for its security maturity to reach "covered". None: any fresh scan covers a project.
 * @property freshnessDays Number of days a scan stays fresh, `null` for the one of the settings
 * @property criticalTargetDays Number of days a CRITICAL finding may stay open before it is overdue,
 * `null` for no target
 * @property highTargetDays Number of days a HIGH finding may stay open before it is overdue, `null` for
 * no target
 */
data class EstateSecuritySpec(
    val expectedKinds: List<ScanKind> = emptyList(),
    val freshnessDays: Int? = null,
    val criticalTargetDays: Int? = null,
    val highTargetDays: Int? = null,
)

/**
 * The marker of an estate.
 */
sealed interface EstateMarkerSpec {

    /** Read up to a promotion level, named. */
    data class Promotion(val level: String) : EstateMarkerSpec

    /** Read up to the deployments done in an environment, on the slots of one qualifier. */
    data class Environment(val environment: String, val qualifier: String = "") : EstateMarkerSpec
}

/**
 * @property key Key of the reading, one of [ReadingKeys]
 * @property windowDays Window of the reading in this estate, the settings one when `null`
 * @property target Target of the reading, in the API units: seconds for a duration, a count per
 * week for a frequency, 0 to 100 for a rate. Whether it is a minimum or a maximum follows from the
 * reading.
 */
data class EstateReadingSpec(
    val key: String,
    val windowDays: Int? = null,
    val target: Double? = null,
)

/**
 * Keys of the readings of the delivery scorecard - `ReadingKeys` on the server side, repeated here
 * rather than depended on for the same reason as the entity names are.
 */
object ReadingKeys {
    const val DELIVERY_LEAD_TIME = "delivery.leadTime"
    const val DELIVERY_FREQUENCY = "delivery.frequency"
    const val DELIVERY_SUCCESS_RATE = "delivery.successRate"
    const val DELIVERY_MTTR = "delivery.mttr"
    const val QUALITY_TEST_PASS_RATE = "quality.testPassRate"
    const val QUALITY_TEST_FLAKINESS = "quality.testFlakiness"
    const val SECURITY_MATURITY = "security.maturity"
    const val SECURITY_REMEDIATION_TIME = "security.remediationTime"
    const val SECURITY_OVERDUE = "security.overdue"

    val ALL = listOf(
        DELIVERY_LEAD_TIME,
        DELIVERY_FREQUENCY,
        DELIVERY_SUCCESS_RATE,
        DELIVERY_MTTR,
        QUALITY_TEST_PASS_RATE,
        QUALITY_TEST_FLAKINESS,
        SECURITY_MATURITY,
        SECURITY_REMEDIATION_TIME,
        SECURITY_OVERDUE,
    )
}
