package net.nemerosa.ontrack.demo.seed

import java.time.Clock
import java.time.Duration
import java.time.LocalDateTime

/**
 * Resets the demo and recreates its dataset, through the Yontrack API.
 *
 * The demo's state is a function of the build, not an accumulation: the program deletes
 * every project and every environment, then recreates the dataset from scratch. Destructive
 * by design, and idempotent because of it — running it twice in a row leaves the same demo.
 *
 * Settings are covered by CasC and users live in Keycloak, so projects, environments, labels,
 * estates, dashboards, widget definitions and the dataset's agents are the only things this has to
 * reset.
 *
 * @param clock Read once per run, so every build creation time in one run shares a
 * reference. Injected so that a test can pin it and compare two runs.
 */
class DemoSeed(
    private val target: DemoTarget,
    private val clock: Clock = Clock.systemUTC(),
    private val log: (String) -> Unit = ::println,
) {

    fun run(fullDataset: DemoDataset) {
        // Before anything is deleted: a dataset the server would reject must not cost the
        // demo its current content.
        fullDataset.validate()
        // Read-only as well, and before the reset for the same reason: a part of the dataset needing
        // something the instance does not offer is left out, rather than failing half-way through
        val capabilities = Capabilities()
        val dataset = withoutUnavailableProjects(fullDataset, capabilities)
        val evidence = dataset.declaresEvidence() && capabilities.available(DemoCapability.EVIDENCE) { reason ->
            log("Leaving out the evidence: ${DemoCapability.EVIDENCE.display} is not available on this instance - $reason")
        }
        // Same reason, one step further: a dataset can be valid and still ask the instance
        // for something it does not run.
        if (dataset.projects.any { it.scm != null }) {
            target.checkScmAvailable()
        }
        // And for the same reason: a SARIF scan needs a licensed feature the instance may not have
        if (dataset.projects.any { project ->
                project.branches.any { branch ->
                    branch.builds.any { build -> build.scans.any { it.format == ScanFormat.SARIF } }
                }
            }
        ) {
            target.checkNativeFindingsFormats()
        }
        // And again: an estate needs a licensed feature the instance may not have
        if (dataset.estates.isNotEmpty()) {
            target.checkScorecardLicensed()
        }
        // And the workflows: the server refuses one naming what it does not run as the workflow is
        // saved, after the reset
        val workflows = dataset.workflows()
        if (workflows.isNotEmpty()) {
            target.checkWorkflowsAvailable(
                executorIds = workflows.flatMap { it.executorIds }.toSet(),
                notificationChannels = workflows.flatMap { it.notificationChannels }.toSet(),
            )
        }
        // And the HTTP calls: their configurations point at the instance's own mock deployment API,
        // which is off unless switched on - and which only the instance can say where it reaches
        val httpMockUrl = if (dataset.httpConfigurations.isNotEmpty()) {
            target.checkHttpMockAvailable()
        } else {
            null
        }
        // Before the reset as well: a seeding account which may not manage account groups is refused
        // here, with nothing deleted. Found or created, never reset - see [DemoDataset.groups] - and
        // the roles they hold go with the projects the reset deletes.
        val groups = dataset.groups.associate { spec ->
            log("Finding or creating the account group ${spec.name}")
            spec.name to target.accountGroup(spec)
        }
        // And the widget definitions: their queries are validated against the schema of the instance
        // as their dashboard is saved, which is the last thing but the estates
        val refusedWidgetDefinitions = dataset.dashboards.flatMap { it.widgetDefinitions }.mapNotNull { definition ->
            target.widgetDefinitionProblems(definition).takeIf { it.isNotEmpty() }?.let { problems ->
                "- ${definition.name}:\n" + problems.joinToString("\n") { "    $it" }
            }
        }
        check(refusedWidgetDefinitions.isEmpty()) {
            "This instance would not publish the widget definitions of the dataset. Nothing was deleted.\n" +
                    refusedWidgetDefinitions.joinToString("\n")
        }
        // The writes through the MCP server: left out where the server is not available
        val agentWrites = dataset.agentWrites?.takeIf {
            capabilities.available(DemoCapability.MCP_SERVER) { reason ->
                log("Leaving out the writes of the agents: ${DemoCapability.MCP_SERVER.display} is not available on this instance - $reason")
            }
        }
        // The authorized clients of the MCP server: left out where its authorization server is not
        // available - neither revoked nor authorized
        val mcpClients = dataset.mcpClients.takeIf {
            it.isNotEmpty() && capabilities.available(DemoCapability.MCP_OAUTH) { reason ->
                log("Leaving out the authorized MCP clients: ${DemoCapability.MCP_OAUTH.display} is not available on this instance - $reason")
            }
        } ?: emptyList()
        val now = LocalDateTime.now(clock)
        reset(dataset.copy(mcpClients = mcpClients))
        create(dataset.copy(agentWrites = agentWrites, mcpClients = mcpClients), now, evidence, httpMockUrl, groups)
    }

    /**
     * What the instance offers, each asked once.
     */
    private inner class Capabilities {
        private val reasons = mutableMapOf<DemoCapability, String?>()

        fun reason(capability: DemoCapability): String? {
            if (capability !in reasons) {
                reasons[capability] = target.unavailable(capability)
            }
            return reasons[capability]
        }

        /**
         * Whether [capability] is available, calling [onUnavailable] with the reason when it is not.
         */
        fun available(capability: DemoCapability, onUnavailable: (String) -> Unit): Boolean {
            val reason = reason(capability)
            return if (reason == null) {
                true
            } else {
                onUnavailable(reason)
                false
            }
        }
    }

    /**
     * The dataset without the projects requiring what the instance does not offer, nor their slots
     * and deployments - `validate` has already ruled out a link from another project to one of them.
     */
    private fun withoutUnavailableProjects(dataset: DemoDataset, capabilities: Capabilities): DemoDataset {
        val left = dataset.projects.filter { project ->
            project.requires.all { capability ->
                capabilities.available(capability) { reason ->
                    log("Leaving out the project ${project.name}: ${capability.display} is not available on this instance - $reason")
                }
            }
        }.map { it.name }.toSet()
        if (left.size == dataset.projects.size) return dataset
        return dataset.copy(
            projects = dataset.projects.filter { it.name in left },
            environments = dataset.environments.map { environment ->
                environment.copy(slots = environment.slots.filter { it.project in left })
            },
            deployments = dataset.deployments.filter { it.build.project in left },
        )
    }

    /** Every workflow of the dataset, on its promotion levels and on its slots. */
    private fun DemoDataset.workflows(): List<WorkflowSpec> =
        projects.flatMap { project ->
            project.branches.flatMap { branch -> branch.promotionLevels.mapNotNull { it.workflow } }
        } + environments.flatMap { environment ->
            environment.slots.flatMap { slot -> slot.workflows.map { WorkflowSpec(it.yaml) } }
        }

    private fun DemoDataset.declaresEvidence(): Boolean =
        projects.any { project ->
            project.branches.any { branch ->
                branch.builds.any { build -> build.validations.any { it.evidence.isNotEmpty() } }
            }
        }

    /**
     * Environments before projects: a slot belongs to both, and deleting the environment
     * takes its slots with it whatever the project deletion happens to cascade.
     *
     * Dashboards go too. They are not projects, but a dashboard a visitor saved — or one an
     * older seed left under a name this one no longer uses — would otherwise outlive every
     * reset, and the demo's state is meant to be a function of the build.
     */
    private fun reset(dataset: DemoDataset) {
        // First: an estate selects its projects by labels, and the server refuses to delete a label an
        // estate still names. Deleting an estate deletes its readings, and nothing else.
        target.estates().forEach { estate ->
            log("Deleting estate ${estate.name}")
            estate.delete()
        }
        target.environments().forEach { environment ->
            log("Deleting environment ${environment.name}")
            environment.delete()
        }
        target.projects().forEach { project ->
            log("Deleting project ${project.name}")
            project.delete()
        }
        target.dashboards().forEach { dashboard ->
            log("Deleting dashboard ${dashboard.name}")
            dashboard.delete()
        }
        // After the dashboards: the server refuses to delete a widget definition a dashboard uses.
        // One it still refuses is used by a dashboard out of reach - the private one of another
        // account - and is left: a definition of the dataset is overwritten when its dashboard is
        // saved, and any other one is somebody's, as that dashboard is.
        target.widgetDefinitions().forEach { definition ->
            log("Deleting widget definition ${definition.name}")
            if (!definition.delete()) {
                log("Leaving the widget definition ${definition.name}: a dashboard out of reach still uses it")
            }
        }
        // After the projects, and for the same reason as the dashboards: a label belongs to
        // the instance rather than to a project, so deleting every project leaves every label
        // behind. Deleting them here is also what makes a second run reproduce the first
        // rather than add to it - Yontrack refuses a second label of the same category and
        // name.
        target.labels().forEach { label ->
            log("Deleting label ${label.display}")
            label.delete()
        }
        // An agent is an account, and outlives the projects the reset deletes; the server refuses a
        // second one of the same slug. Only the ones the dataset declares: any other agent of the
        // instance was registered by somebody, and is theirs.
        val agents = dataset.agents.map { it.identifier }.toSet()
        target.agents().filter { it.identifier in agents }.forEach { agent ->
            log("Deleting agent ${agent.identifier}")
            agent.delete()
        }
        // An authorized client of the MCP server is a grant of the seeding account, which outlives the
        // projects as well. Only the ones the dataset declares: any other one was authorized by
        // whoever visits the demo with this account, and is theirs.
        if (dataset.mcpClients.isNotEmpty()) {
            val mcpClients = dataset.mcpClients.map { it.name }.toSet()
            target.mcpClients().filter { it.name in mcpClients }.forEach { client ->
                log("Revoking the authorized MCP client ${client.name}")
                client.revoke()
            }
        }
    }

    /**
     * @param evidence Whether the instance takes evidence
     * @param httpMockUrl Where the backend reaches its mock deployment API, when the dataset calls it
     * @param groups The account groups of the dataset, by name, which the projects grant roles to
     */
    private fun create(
        dataset: DemoDataset,
        now: LocalDateTime,
        evidence: Boolean,
        httpMockUrl: String?,
        groups: Map<String, DemoAccountGroup>,
    ) {
        // Before anything is created through them, and revoked whatever happens: they are the tokens
        // of the account the seed runs as, an administrator's
        val tokens = dataset.projects
            .flatMap { project -> project.branches.flatMap { branch -> branch.builds.mapNotNull { it.token } } }
            .distinct()
            .associateWith { name ->
                log("Generating the API token $name")
                target.openToken(name)
            }
        try {
            create(dataset, now, evidence, httpMockUrl, groups, tokens + agentTokens(dataset))
        } finally {
            tokens.values.forEach { token ->
                log("Revoking the API token ${token.name}")
                token.revoke()
            }
        }
    }

    /**
     * Registers the agents of the dataset, and opens a token for each of its agent sessions, keyed by
     * [sessionKey]. The tokens of the agents are kept - see [DemoAgent.generateToken].
     */
    private fun agentTokens(dataset: DemoDataset): Map<String, DemoToken> {
        val agentTokens = dataset.agents.associate { spec ->
            log("Registering agent ${spec.identifier}")
            val agent = target.registerAgent(spec)
            registeredAgents[spec.slug] = agent
            if (spec.readOnlyToken) {
                agent.generateToken(AGENT_READ_ONLY_TOKEN, readOnly = true)
            }
            spec.slug to agent.generateToken(AGENT_TOKEN)
        }
        return dataset.agentSessions().associate { session ->
            sessionKey(session) to agentTokens.getValue(session.agent).inSession(session)
        }
    }

    /** The agents registered by this run, by slug */
    private val registeredAgents = mutableMapOf<String, DemoAgent>()

    private fun DemoDataset.agentSessions(): List<AgentSessionSpec> =
        (projects.flatMap { project -> project.branches.flatMap { branch -> branch.builds.mapNotNull { it.agent } } } +
                deployments.mapNotNull { it.agent } + listOfNotNull(agentWrites?.session)).distinct()

    /**
     * The writes of an agent through the MCP server (#2305): at once in `auto`, then left pending in
     * `confirm` - the mode of the agent cannot be above the ceiling, so the ceiling goes up first and
     * down last.
     */
    private fun agentWrites(spec: AgentWritesSpec, tokens: Map<String, DemoToken>) {
        val agent = registeredAgents.getValue(spec.session.agent)
        val token = tokens.getValue(sessionKey(spec.session))
        log("Setting the ceiling of the agent write modes to AUTO")
        target.setAgentWriteCeiling("AUTO")
        log("Setting the write mode of ${agent.identifier} to AUTO")
        agent.setWriteMode("AUTO")
        spec.auto.forEach { write ->
            log("Calling ${write.tool} through the MCP server as ${agent.identifier}, in auto")
            val result = token.callMcpTool(write.tool, write.arguments)
            check(result.path("status").asString("") != "pending") {
                "${write.tool} was left pending in the auto mode: $result"
            }
        }
        log("Setting the write mode of ${agent.identifier} to CONFIRM")
        agent.setWriteMode("CONFIRM")
        log("Setting the ceiling of the agent write modes to CONFIRM")
        target.setAgentWriteCeiling("CONFIRM")
        spec.confirm.forEach { write ->
            log("Calling ${write.tool} through the MCP server as ${agent.identifier}, in confirm")
            val result = token.callMcpTool(write.tool, write.arguments)
            check(result.path("status").asString("") == "pending") {
                "${write.tool} was not left pending in the confirm mode: $result"
            }
        }
    }

    private fun create(
        dataset: DemoDataset,
        now: LocalDateTime,
        evidence: Boolean,
        httpMockUrl: String?,
        groups: Map<String, DemoAccountGroup>,
        tokens: Map<String, DemoToken>,
    ) {
        val projects = mutableMapOf<String, DemoProject>()
        val branches = mutableMapOf<Pair<String, String>, DemoBranch>()
        val builds = mutableMapOf<BuildRef, DemoBuild>()
        // Left out of the ladders of their builds, and made once the deployments have run - see below
        val heldLadders = mutableListOf<HeldLadder>()
        // Made by the promotions, and waited for once every promotion has been made - see below
        val httpCalls = mutableListOf<PendingHttpCall>()

        // Before the projects: an `http` subscription names its configuration, and the server refuses
        // one naming a configuration which does not exist. Overwritten rather than reset: a
        // configuration belongs to the instance, and the one the previous run left behind may point
        // at a backend which has since moved.
        dataset.httpConfigurations.forEach { spec ->
            val url = checkNotNull(httpMockUrl) { "No mock deployment API to point ${spec.name} at" }
            log("Saving the HTTP configuration ${spec.name} on $url")
            target.saveHttpConfiguration(spec.name, url)
        }

        // Before the projects: a project is given its labels as it is created, and the
        // assignment is written with label *ids*, so every label has to exist first.
        val labels = dataset.labels.associate { spec ->
            log("Creating label ${spec.display}")
            spec.display to target.createLabel(spec)
        }

        dataset.projects.forEach { spec ->
            log("Creating project ${spec.name}")
            val project = target.createProject(spec.name, spec.description)
            projects[spec.name] = project
            // Before the branches: a branch maps onto a branch of the repository the
            // project is pointed at here, and a commit is linked to its issues as it is
            // registered, so the issues have to be in place first.
            spec.scm?.let { project.configureScm(it) }
            if (spec.favourite) project.markAsFavourite()
            // One call, whatever the project carries: the server replaces the whole set.
            if (spec.labels.isNotEmpty()) {
                project.setLabels(spec.labels.map { labels.getValue(it) })
            }
            if (spec.notGrantedMedals) project.enableNotGrantedMedals()
            spec.groupRoles.forEach { groupRoles ->
                groupRoles.roles.forEach { role ->
                    log("Granting ${role.id} on ${spec.name} to the account group ${groupRoles.group}")
                    project.grantRole(groups.getValue(groupRoles.group), role)
                }
            }
            spec.branches.forEach { branchSpec ->
                branches[spec.name to branchSpec.name] =
                    createBranch(spec, branchSpec, project, now, builds, tokens, evidence, heldLadders, httpCalls)
            }
        }

        // Second pass: a build can use a build of a project created later on.
        dataset.projects.forEach { spec ->
            spec.branches.forEach { branchSpec ->
                branchSpec.builds.forEach { buildSpec ->
                    val build = builds.getValue(BuildRef(spec.name, branchSpec.name, buildSpec.name))
                    buildSpec.links.forEach { ref ->
                        build.linkTo(builds.resolve(ref), ref.qualifier)
                    }
                }
            }
        }

        // Keyed by environment, project *and* qualifier: a project can have several slots in the
        // same environment, and `canary` is a different slot from the default one.
        val slots = mutableMapOf<Triple<String, String, String>, DemoSlot>()
        dataset.environments.forEach { spec ->
            log("Creating environment ${spec.name}")
            val environment = target.createEnvironment(
                name = spec.name,
                order = spec.order,
                description = spec.description,
                tags = spec.tags,
            )
            spec.slots.forEach { slotSpec ->
                val slot = environment.createSlot(
                    projects.getValue(slotSpec.project),
                    slotSpec.qualifier,
                    slotSpec.description,
                )
                if (slotSpec.agentsAdmitted) {
                    log("Admitting agents on slot ${slotName(spec, slotSpec)}")
                    slot.admitAgents()
                }
                // Before any deployment: the rules are what a deployment is checked against, and
                // adding them afterwards would leave the slot holding a build it now refuses
                slotSpec.admissionRules.forEach { ruleSpec ->
                    log("Adding admission rule ${ruleSpec.name} to slot ${slotName(spec, slotSpec)}")
                    slot.addAdmissionRule(ruleSpec)
                }
                slots[Triple(spec.name, slotSpec.project, slotSpec.qualifier)] = slot
            }
        }

        // After every slot exists, and in declaration order: an `environment` admission rule asks
        // what is deployed in another slot at that moment
        fun deploy(spec: DeploymentSpec) {
            val ref = spec.build
            log("Deploying ${ref.build} of ${ref.project}/${ref.branch} to ${spec.environment} (${spec.stopAt})")
            slots.getValue(Triple(spec.environment, ref.project, spec.qualifier))
                .deploy(
                    build = builds.resolve(ref),
                    stopAt = spec.stopAt,
                    times = spec.at?.let { deploymentTimes(it.resolve(now), now) },
                    message = spec.message,
                    overrides = spec.overrides,
                    token = spec.agent?.let { tokens.getValue(sessionKey(it)) },
                )
        }
        dataset.deployments.filterNot { it.afterPromotionWorkflows }.forEach(::deploy)

        // The promotions to a level carrying a workflow, once the deployments have run - a workflow
        // deploying to a slot needs the slot, and its admission rules read what the others hold - and
        // one at a time, waiting for each workflow to finish: its nodes deploy and promote, and a seed
        // going on without waiting would race them. Oldest build first, as a real pipeline would have
        // run them, so that a slot both deploy to ends up holding the newer one.
        heldLadders.sortedBy { it.creation }.forEach { promotion ->
            promotion.ladder.forEach { rung ->
                val expected = rung.expected
                if (expected == null) {
                    promotion.build.promote(rung.promotionLevel, "", rung.at, byPerson = rung.byPerson)
                } else {
                    log("Promoting ${promotion.where} to ${rung.promotionLevel}, and waiting for its workflow")
                    val run = promotion.build.promoteThroughWorkflow(rung.promotionLevel, "", rung.at, byPerson = rung.byPerson)
                    check(run.outcome == expected) {
                        "The workflow of ${rung.promotionLevel} ended ${run.outcome} on ${promotion.where}, " +
                                "where the dataset expects $expected" +
                                run.errors.takeIf { it.isNotEmpty() }?.joinToString(prefix = ": ", separator = "; ").orEmpty()
                    }
                }
            }
        }

        // The deployments reading what a workflow deployed
        dataset.deployments.filter { it.afterPromotionWorkflows }.forEach(::deploy)

        // AFTER the deployments, unlike the admission rules. A `CANDIDATE` or `RUNNING` workflow is
        // a hard gate: the deployment cannot start, or cannot finish, until it has passed, and a
        // workflow runs asynchronously. Configuring one first would leave every deployment below
        // racing a workflow, which is how a reset that has to be reliable becomes flaky.
        dataset.environments.forEach { spec ->
            spec.slots.forEach { slotSpec ->
                slotSpec.workflows.forEach { workflowSpec ->
                    log("Adding ${workflowSpec.trigger} workflow to slot ${slotName(spec, slotSpec)}")
                    slots.getValue(Triple(spec.name, slotSpec.project, slotSpec.qualifier))
                        .addWorkflow(workflowSpec)
                }
            }
        }

        // Once everything else of their builds is there - deployments included - so that the
        // `validation.deleted` entries of the cascade come last in their trails, as a stamp retired
        // after the release would
        dataset.projects.forEach { project ->
            project.branches.forEach { branch ->
                branch.validationStamps.filter { it.deleted }.forEach { stamp ->
                    log("Deleting the validation stamp ${stamp.name} of ${project.name}/${branch.name}")
                    branches.getValue(project.name to branch.name).deleteValidationStamp(stamp.name)
                }
            }
        }

        // Last of the trails: an entry is rewritten once it exists, and the ones after it are left
        // alone, so that the verification breaks at the tampered one and nowhere else
        dataset.projects.forEach { project ->
            project.branches.forEach { branch ->
                branch.builds.forEach { build ->
                    build.tampering?.let { tampering ->
                        log("Tampering with entry ${tampering.seq} of the trail of ${project.name}/${branch.name}/${build.name}")
                        builds.getValue(BuildRef(project.name, branch.name, build.name)).tamper(tampering)
                    }
                }
            }
        }

        // Once every promotion has been made, the held ones included: an `http` call runs in the
        // background, and waits for what it started to finish. Waited for rather than left running, so
        // that the demo is the same at the end of every reset, and a call failing - the backend not
        // reaching its mock deployment API - stops the seed instead of passing unnoticed.
        httpCalls.forEach { call ->
            log("Waiting for the ${call.spec.name} call of the promotion of ${call.where} to ${call.promotionLevel}")
            val run = call.build.awaitHttpCall(call.promotionLevel, call.spec)
            check(run.succeeded) {
                "The ${call.spec.name} call of the promotion of ${call.where} to ${call.promotionLevel} " +
                        "failed after ${run.attempts} attempt(s): ${run.message}"
            }
        }

        // The writes of an agent through the MCP server, once every build they name exists, and before
        // the estates and the scorecards, which read the build it creates. The pending ones expire after
        // `ontrack.config.extension.ai.agent-actions.expiry`.
        dataset.agentWrites?.let { agentWrites(it, tokens) }

        // The write mode of the AI chat of the account the seed runs as, within its ceiling (#2311):
        // whatever the MCP server, the chat being enabled by the deployment
        dataset.chatWriteMode?.let { mode ->
            log("Setting the write mode of the AI chat, and its ceiling, to $mode")
            target.setChatWriteMode(mode)
        }

        // The authorized clients of the MCP server of the account the seed runs as (#2314), through the
        // real OAuth flow
        dataset.mcpClients.forEach { spec ->
            log("Authorizing the MCP client ${spec.name}")
            target.authorizeMcpClient(spec)
        }

        dataset.dashboards.forEach { dashboard ->
            dashboard.widgetDefinitions.forEach { log("Saving widget definition ${it.name}") }
            log("Saving dashboard ${dashboard.name}")
            target.saveDashboard(dashboard)
        }

        // Last but one: an estate reads the projects carrying its labels, and their builds,
        // promotions, test runs and deployments - all of which exist by now.
        dataset.estates.forEach { spec ->
            log("Creating estate ${spec.name}")
            target.createEstate(spec)
        }

        // Last: the readings are computed by a daily job, so without this the scorecard of every
        // project reads "not computed" until the next night. A project's recompute covers every set
        // it is in, the estates' included.
        dataset.projects.forEach { spec ->
            log("Computing the scorecard of ${spec.name}")
            projects.getValue(spec.name).recomputeScorecard()
        }
    }

    /**
     * The steps of a deployment starting at [start], a quarter of an hour apart - squeezed, like the
     * ladder of a build, into whatever time there is between [start] and the reset, so that a
     * deployment of the newest build does not end in the future.
     */
    private fun deploymentTimes(start: LocalDateTime, now: LocalDateTime): DeploymentTimes {
        val available = Duration.between(start, now).coerceAtLeast(Duration.ZERO)
        val step = minOf(Duration.ofMinutes(15), available.dividedBy(3))
        return DeploymentTimes(
            start = start,
            running = start.plus(step),
            end = start.plus(step.multipliedBy(2)),
        )
    }

    private fun createBranch(
        projectSpec: ProjectSpec,
        spec: BranchSpec,
        project: DemoProject,
        now: LocalDateTime,
        builds: MutableMap<BuildRef, DemoBuild>,
        tokens: Map<String, DemoToken>,
        evidence: Boolean,
        heldLadders: MutableList<HeldLadder>,
        httpCalls: MutableList<PendingHttpCall>,
    ): DemoBranch {
        val branch = project.createBranch(spec.name, spec.description)
        spec.scmBranch?.let { branch.configureScmBranch(it) }
        if (spec.favourite) branch.markAsFavourite()
        spec.buildFilters.forEach { branch.shareBuildFilter(it) }
        spec.promotionLevels.forEach { branch.createPromotionLevel(it.name, it.description, it.workflow) }
        spec.validationStamps.forEach { branch.createValidationStamp(it.name, it.description, it.findings, it.tests, it.chml, it.onPromotion, it.dataType) }
        spec.validationStamps.filter { it.nonAgentEvidence }.forEach { branch.restrictEvidenceToNonAgents(it.name) }
        spec.validationStamps.forEach { stamp ->
            stamp.schedule?.let {
                branch.setValidationSchedule(
                    stamp.name, it,
                    latestBuild = stamp.scheduleOnLatestBuild,
                    timeZone = stamp.scheduleTimeZone,
                    triggerText = stamp.scheduleTriggerText,
                )
            }
            stamp.timeoutMinutes?.let { branch.setValidationTimeout(stamp.name, it) }
            stamp.stuckAlertMail?.let { branch.subscribeValidationStuckMail(stamp.name, it) }
        }
        // A third pass, after both: auto promotion and promotion dependencies name other promotion
        // levels and validation stamps of the same branch, and the property is written with their
        // ids, so all of them have to exist first. Before the builds, so that a build promoted here
        // is promoted against the configuration the demo ships with rather than against a branch
        // still being configured.
        spec.promotionLevels.forEach { promotionLevel ->
            promotionLevel.autoPromotion?.let { branch.setAutoPromotion(promotionLevel.name, it) }
            promotionLevel.dependsOn.takeIf { it.isNotEmpty() }
                ?.let { branch.setPromotionDependencies(promotionLevel.name, it) }
            // The condition names nothing, but it reads the branch's promotion level order, so it
            // belongs in this pass with the two properties which do name things
            if (promotionLevel.requiresPreviousPromotion) {
                branch.setPreviousPromotionCondition(promotionLevel.name, true)
            }
            if (promotionLevel.agentsAdmitted) {
                branch.admitAgents(promotionLevel.name)
            }
            // Names stamps of the branch, like the auto promotion
            promotionLevel.assistedBuildsRequire.takeIf { it.isNotEmpty() }
                ?.let { branch.setAssistedBuildsRequire(promotionLevel.name, it) }
            // Before the builds, so that their promotions make the calls
            promotionLevel.httpCalls.forEach { call ->
                log("Subscribing ${promotionLevel.name} of ${projectSpec.name}/${spec.name} to the HTTP call ${call.name}")
                branch.subscribeHttpCall(promotionLevel.name, call)
            }
        }
        // What an agent does itself, and what a person does for it: the agent policy, read off the dataset
        val agentsAdmitted = spec.promotionLevels.filter { it.agentsAdmitted }.map { it.name }.toSet()
        val nonAgentStamps = spec.validationStamps.filter { it.nonAgentEvidence }.map { it.name }.toSet()
        // The data types of the stamps whose runs may declare their data (#2279)
        val dataTypeIds = spec.validationStamps.mapNotNull { stamp ->
            (stamp.dataType?.id ?: stamp.chml?.let { CHML_DATA_TYPE_ID })?.let { stamp.name to it }
        }.toMap()
        // The condition fails closed, so a promotion to a gated level waits for the assisted change
        val gated = spec.promotionLevels.filter { it.assistedBuildsRequire.isNotEmpty() }.map { it.name }.toSet()
        // Only where an auto promotion can fire - see below
        val promotionsFirst = spec.promotionLevels.any { it.autoPromotion != null }
        // Promoted to once the deployments have run - see `create`
        val workflows = spec.promotionLevels.mapNotNull { level -> level.workflow?.let { level.name to it } }.toMap()
        spec.builds.forEach { buildSpec ->
            val creation = buildSpec.creation.resolve(now)
            val build = branch.createBuild(
                name = buildSpec.name,
                description = buildSpec.description,
                creation = creation,
                token = buildSpec.token?.let { tokens.getValue(it) }
                    ?: buildSpec.agent?.let { tokens.getValue(sessionKey(it)) },
            )
            val byAgent = buildSpec.agent != null
            builds[BuildRef(projectSpec.name, spec.name, buildSpec.name)] = build
            // The calls of every level the build is promoted to, waited for once per level and
            // subscription: a build promoted twice to a level calls twice, and both are waited for at once
            buildSpec.promotionLevels.distinct().forEach { promotionLevel ->
                spec.promotionLevels.find { it.name == promotionLevel }?.httpCalls?.forEach { call ->
                    httpCalls += PendingHttpCall(
                        build = build,
                        where = "${projectSpec.name}/${spec.name}/${buildSpec.name}",
                        promotionLevel = promotionLevel,
                        spec = call,
                    )
                }
            }
            buildSpec.release?.let { build.setRelease(it) }
            // The build is built from the last commit declared for it; the ones before are
            // the work that went into it, and are what the change log with the previous
            // build shows.
            buildSpec.commits
                .map { commit -> branch.registerCommit(commit) }
                .lastOrNull()
                ?.let { build.setCommit(it) }
            // One hour per step, so the validations and the promotions of a build are ordered and
            // the lead time charts have something other than a flat zero to draw - but squeezed
            // into whatever time the build actually has behind it, because the newest build of the
            // dataset is hours old and an hour per step would date its ladder in the FUTURE. A
            // checkpoint saying a build was promoted in four hours' time reads as a defect in
            // Yontrack.
            //
            // Validations take the lower steps and the promotions climb on top of them: a
            // validation is what grants the promotions naming it, so a run dated after them -
            // which is what every run was, being stamped at the moment of the reset (#1718) -
            // reads as the stamp having run hours after the promotion it granted.
            // A scan is a validation like any other, and takes its rung above the plain ones - and
            // above the test runs, which are validations as well
            val validationCount = buildSpec.validations.size + buildSpec.tests.size + buildSpec.scans.size
            val promotionCount = buildSpec.promotionLevels.size
            val steps = validationCount + promotionCount
            val available = Duration.between(creation, now).coerceAtLeast(Duration.ZERO)
            // One step MORE than the ladder has, when the hour has to give: the squeeze otherwise
            // lands the top rung exactly on the reset, and the newest build of the demo - the one
            // every visitor looks at first - reads as having been promoted a few seconds ago.
            val step = if (steps > 0) {
                minOf(Duration.ofHours(1), available.dividedBy(steps + 1L))
            } else {
                Duration.ZERO
            }
            // On a branch with an auto promotion, the promotions are still CREATED before the
            // validations, whatever the times say. `AutoPromotionEventListener` promotes a build the
            // moment a run completes the set a level names, and it stamps that run with the time of
            // the call rather than with the time of the validation - so seeding the runs first would
            // hand the demo a second, same-level promotion dated at the reset, which is the very
            // reading this is fixing.
            //
            // Everywhere else they come after, as they would in a real pipeline: the trail of a
            // build records its changes in the order they are made, whatever times they claim, and
            // a trail where a build is promoted to GOLD before any of its validations ran is the
            // wrong story to tell an auditor.
            val promote = {
                if (buildSpec.commits.isNotEmpty() && buildSpec.promotionLevels.any { it in gated }) {
                    build.awaitAssistedChange()
                }
                // From the first level carrying a workflow on, the ladder is held back: the rest of
                // it comes after what the workflow does, as in a real pipeline. Dated on their rungs
                // all the same - the promotions are what the build reached then, and only what the
                // workflow does is of the reset.
                val held = mutableListOf<HeldLadder.Rung>()
                buildSpec.promotionLevels.forEachIndexed { index, promotionLevel ->
                    val at = creation.plus(step.multipliedBy(validationCount + index + 1L))
                    val byPerson = byAgent && promotionLevel !in agentsAdmitted
                    val workflow = workflows[promotionLevel]
                    if (workflow != null || held.isNotEmpty()) {
                        held += HeldLadder.Rung(promotionLevel, at, byPerson, workflow?.expected)
                    } else {
                        build.promote(promotionLevel, "", at, byPerson = byPerson)
                    }
                }
                if (held.isNotEmpty()) {
                    heldLadders += HeldLadder(
                        build = build,
                        where = "${projectSpec.name}/${spec.name}/${buildSpec.name}",
                        creation = creation,
                        ladder = held,
                    )
                }
            }
            if (promotionsFirst) promote()
            buildSpec.validations.forEachIndexed { index, validation ->
                val run = build.validate(
                    validation.validationStamp,
                    validation.status,
                    validation.description,
                    creation.plus(step.multipliedBy(index + 1L)),
                    byPerson = byAgent && validation.validationStamp in nonAgentStamps,
                    data = validation.data?.let { data ->
                        RunDataSpec(dataTypeIds.getValue(validation.validationStamp), data)
                    },
                )
                // Posted by the pipeline with the run, the evidence comes first; a person then looks
                // at the run, which is when its status changes and a file attached by mistake goes
                val attached = if (evidence) {
                    validation.evidence.map { spec ->
                        log("Attaching ${spec.fileName} to ${validation.validationStamp} of ${projectSpec.name}/${buildSpec.name}")
                        spec to run.attachEvidence(spec, EvidenceFiles.content(spec.resource))
                    }
                } else {
                    emptyList()
                }
                validation.statusChanges.forEach { run.changeStatus(it) }
                attached.filter { (spec, _) -> spec.deleted }.forEach { (spec, attachedEvidence) ->
                    log("Deleting the evidence ${spec.fileName} of ${validation.validationStamp} of ${projectSpec.name}/${buildSpec.name}")
                    attachedEvidence.delete()
                }
            }
            // In the order they are declared, each on its own rung: a failed run followed by a passed
            // one of the same stamp is what makes the build flaky, and the order of the runs is all
            // the server reads it from
            buildSpec.tests.forEachIndexed { index, run ->
                build.validateWithTests(
                    run = run,
                    at = creation.plus(step.multipliedBy(buildSpec.validations.size + index + 1L)),
                )
            }
            buildSpec.scans.forEachIndexed { index, scan ->
                build.scan(
                    scan = scan,
                    report = FindingsReports.render(scan, now.toLocalDate()),
                    at = creation.plus(
                        step.multipliedBy(buildSpec.validations.size + buildSpec.tests.size + index + 1L)
                    ),
                )
            }
            if (!promotionsFirst) promote()
            // Starts reported by the pipelines (#2291), after the runs: shortly before the reset
            buildSpec.starts.forEach { start ->
                build.startValidation(start.validationStamp, now.minus(start.ago), start.url)
            }
            // Repeated runs (#2278): after the ladder, the series ending shortly before the reset
            buildSpec.repeatedRuns.forEach { repeated ->
                val count = repeated.statuses.size.toLong()
                val interval = minOf(repeated.interval, available.dividedBy(count + 1))
                val last = now.minus(interval.dividedBy(3))
                repeated.statuses.forEachIndexed { index, status ->
                    build.validate(
                        repeated.validationStamp,
                        status,
                        repeated.description,
                        last.minus(interval.multipliedBy(count - 1 - index)),
                    )
                }
            }
        }
        return branch
    }

    /**
     * The ladder of a build from its first level carrying a workflow on, held back until the
     * deployments have run.
     *
     * @property creation Creation of the build, which orders the held ladders
     */
    private class HeldLadder(
        val build: DemoBuild,
        val where: String,
        val creation: LocalDateTime,
        val ladder: List<Rung>,
    ) {
        /**
         * @property expected How the workflow of the level is expected to end, `null` for a level
         * carrying none
         */
        class Rung(
            val promotionLevel: String,
            val at: LocalDateTime,
            val byPerson: Boolean,
            val expected: WorkflowOutcome?,
        )
    }

    /**
     * The call of an `http` subscription a promotion of [build] makes, waited for at the end.
     */
    private class PendingHttpCall(
        val build: DemoBuild,
        val where: String,
        val promotionLevel: String,
        val spec: HttpCallSpec,
    )

    // validate() has already ruled out a reference the dataset does not create.
    private fun Map<BuildRef, DemoBuild>.resolve(ref: BuildRef): DemoBuild =
        getValue(ref.target)

    /** How a slot reads in the log: "production/petclinic", or "production/petclinic [canary]". */
    private fun slotName(spec: EnvironmentSpec, slotSpec: SlotSpec): String =
        "${spec.name}/${slotSpec.project}" +
                (slotSpec.qualifier.takeIf { it.isNotBlank() }?.let { " [$it]" } ?: "")

    companion object {
        /**
         * Name of the token each agent of the dataset acts through - kept, see [DemoAgent.generateToken].
         */
        const val AGENT_TOKEN = "demo-seed"

        /**
         * Name of the read-only token of an agent declaring one ([AgentSpec.readOnlyToken]) - kept like
         * the other one, and acted through by nothing: it is there for its marker on the agent's page.
         */
        const val AGENT_READ_ONLY_TOKEN = "demo-read-only"

        /**
         * How an agent session keys the tokens of the seed, beside the names of the tokens of the
         * account it runs as: a token name has no `[`, which an agent identifier always has.
         */
        fun sessionKey(session: AgentSessionSpec): String = "${session.agent}[agent]#${session.id}"
    }
}
