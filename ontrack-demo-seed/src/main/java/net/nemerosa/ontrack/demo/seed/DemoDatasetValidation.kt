package net.nemerosa.ontrack.demo.seed

import net.nemerosa.ontrack.json.getTextField
import java.time.LocalDateTime

/**
 * Checks a dataset against the rules Yontrack would enforce, before anything is deleted.
 *
 * The seed is destructive by design, and it deletes before it creates. Without this, a
 * dataset the server rejects half-way through — an illegal name, a promotion level the
 * branch never declares — leaves the demo wiped and partly rebuilt, which is worse than
 * either the old demo or the new one. "Destructive by design" must not mean "blank on
 * failure".
 *
 * @throws IllegalArgumentException with every problem found, not just the first: fixing a
 * dataset one error per run is a poor way to spend a reset.
 */
fun DemoDataset.validate() {
    val problems = mutableListOf<String>()

    fun checkName(name: String, what: String) {
        if (!ENTITY_NAME.matches(name)) {
            problems += "$what name \"$name\" can only have letters, digits, dots, dashes or underscores."
        }
    }

    val buildRefs = mutableSetOf<BuildRef>()

    // Labels first: a project names them, so what is declared here has to be known before the
    // projects are walked.
    val labelDisplays = mutableSetOf<String>()
    labels.forEach { label ->
        label.category?.let { category ->
            if (!LABEL_NAME.matches(category)) {
                problems += "Label category \"$category\" can only have letters, digits, dots, " +
                        "dashes or underscores."
            }
        }
        if (!LABEL_NAME.matches(label.name)) {
            problems += "Label name \"${label.name}\" can only have letters, digits, dots, " +
                    "dashes or underscores."
        }
        if (!LABEL_COLOR.matches(label.color)) {
            problems += "The ${label.display} label is coloured \"${label.color}\"; " +
                    "a label colour is a #RRGGBB string."
        }
        if (!labelDisplays.add(label.display)) {
            problems += "The dataset declares the ${label.display} label twice, and Yontrack " +
                    "refuses a second label of the same category and name."
        }
    }

    // Account groups too: a project grants them roles, by name
    val groupNames = mutableSetOf<String>()
    groups.forEach { group ->
        if (group.name.isBlank()) {
            problems += "An account group needs a name."
        } else if (!groupNames.add(group.name)) {
            problems += "The dataset declares the account group ${group.name} twice."
        }
    }

    // Agents next: builds and deployments name them, by slug
    val agentSlugs = mutableSetOf<String>()
    agents.forEach { agent ->
        if (!AGENT_SLUG.matches(agent.slug)) {
            problems += "Agent slug \"${agent.slug}\" must have 1 to 32 lowercase letters, digits or dashes."
        }
        if (!agentSlugs.add(agent.slug)) {
            problems += "The dataset declares the agent ${agent.identifier} twice."
        }
        if (agent.displayName.isBlank() || agent.tool.isBlank()) {
            problems += "Agent ${agent.identifier} needs a display name and a tool."
        }
    }

    // The writes through the MCP server: by an agent of the dataset
    agentWrites?.let { writes ->
        if (writes.session.agent !in agentSlugs) {
            problems += "The writes through the MCP server are by the agent ${writes.session.agent}, which the dataset does not declare."
        }
        if (writes.auto.isEmpty() && writes.confirm.isEmpty()) {
            problems += "The writes through the MCP server declare no write."
        }
        (writes.auto + writes.confirm).forEach { write ->
            if (write.tool !in AGENT_WRITE_TOOLS) {
                problems += "The MCP server has no write tool ${write.tool}."
            }
        }
    }

    // The authorized clients of the MCP server: told apart by their name, which the reset revokes them
    // by, and registered with a redirect URI the server accepts - https, or a loopback http one
    val mcpClientNames = mutableSetOf<String>()
    mcpClients.forEach { client ->
        if (client.name.isBlank()) {
            problems += "An authorized MCP client needs a name."
        } else if (!mcpClientNames.add(client.name)) {
            problems += "The dataset declares the authorized MCP client ${client.name} twice."
        }
        if (!MCP_REDIRECT_URI.matches(client.redirectUri)) {
            problems += "The authorized MCP client ${client.name} redirects to ${client.redirectUri}, " +
                    "which is neither an https URL nor a loopback http one."
        }
    }

    /**
     * What the server would make of an agent session: an agent it knows, an identifier it keeps, and
     * a link it does not drop - it drops one which is not an absolute `https` URL, with a warning only.
     */
    fun checkSession(session: AgentSessionSpec, where: String) {
        if (session.agent !in agentSlugs) {
            problems += "$where is run by the agent ${session.agent}, which the dataset never registers."
        }
        if (session.id.isBlank() || session.id.length > 255) {
            problems += "$where names an agent session of 1 to 255 characters, not \"${session.id}\"."
        }
        session.link?.let { link ->
            if (!isAbsoluteHttps(link)) {
                problems += "$where links to the agent session \"$link\", which is not an absolute https URL: " +
                        "the server would drop it."
            }
        }
    }

    // Creation times are resolved against one arbitrary but fixed instant: `DaysAgo` is
    // monotonic in it, so which instant it is does not change the order it yields. Only a
    // branch mixing `DaysAgo` and `At` builds could read differently under another one, and
    // a branch doing that has no stable order to check in the first place.
    val reference = LocalDateTime.of(2000, 1, 1, 0, 0)

    // HTTP configurations before the projects: the `http` subscriptions of their promotion levels name
    // them, and the server refuses a subscription naming a configuration which does not exist
    val httpConfigurationNames = mutableSetOf<String>()
    httpConfigurations.forEach { configuration ->
        checkName(configuration.name, "HTTP configuration")
        if (!httpConfigurationNames.add(configuration.name)) {
            problems += "The dataset declares the HTTP configuration ${configuration.name} twice."
        }
    }

    projects.forEach { project ->
        checkName(project.name, "Project")
        // A label naming nothing is a typo here for the same reason a promotion dependency is:
        // the seed would fail half-way through the reset, with the demo already deleted.
        project.labels.forEach { label ->
            if (label !in labelDisplays) {
                problems += "Project ${project.name} carries the $label label, " +
                        "which the dataset never creates."
            }
        }
        project.labels.groupingBy { it }.eachCount()
            .filterValues { it > 1 }
            .keys
            .forEach { label ->
                problems += "Project ${project.name} carries the $label label twice."
            }
        // A group naming nothing would fail half-way through the reset, as a label would
        project.groupRoles.forEach { groupRoles ->
            if (groupRoles.group !in groupNames) {
                problems += "Project ${project.name} grants roles to the account group ${groupRoles.group}, " +
                        "which the dataset never creates."
            }
            if (groupRoles.roles.isEmpty()) {
                problems += "Project ${project.name} grants no role to the account group ${groupRoles.group}."
            }
        }
        project.groupRoles
            .flatMap { groupRoles -> groupRoles.roles.map { groupRoles.group to it } }
            .groupingBy { it }.eachCount()
            .filterValues { it > 1 }
            .keys
            .forEach { (group, role) ->
                problems += "Project ${project.name} grants ${role.id} to the account group $group twice."
            }
        project.scm?.issues?.forEach { issue ->
            if (!ISSUE_KEY.matches(issue.key)) {
                problems += "The ${project.name} project declares the issue \"${issue.key}\", " +
                        "which the mock issue service would not recognise in a commit message: " +
                        "it reads keys of the ABC-123 shape only."
            }
        }
        project.branches.forEach { branch ->
            checkName(branch.name, "Branch")
            if (branch.scmBranch != null && project.scm == null) {
                problems += "Branch ${branch.name} of ${project.name} follows the SCM branch " +
                        "\"${branch.scmBranch}\", but the project declares no SCM."
            }
            val promotionLevels = branch.promotionLevels.map { it.name }.toSet()
            val validationStamps = branch.validationStamps.map { it.name }.toSet()
            branch.promotionLevels.forEach { checkName(it.name, "Promotion level") }
            branch.validationStamps.forEach { checkName(it.name, "Validation stamp") }
            val findingsStamps = branch.validationStamps.filter { it.findings != null }.map { it.name }.toSet()
            val testsStamps = branch.validationStamps.filter { it.tests }.map { it.name }.toSet()
            // The stamps whose runs may declare their data (#2279)
            val dataStamps = branch.validationStamps.filter { it.dataType != null || it.chml != null }.map { it.name }.toSet()
            branch.validationStamps.filter { it.dataType != null }.forEach { stamp ->
                if (stamp.findings != null || stamp.tests || stamp.chml != null || stamp.onPromotion != null) {
                    problems += "Validation stamp ${stamp.name} of ${project.name}/${branch.name} declares a data " +
                            "type, but has one already."
                }
            }
            (findingsStamps intersect testsStamps).forEach { stamp ->
                problems += "Validation stamp $stamp of ${project.name}/${branch.name} is both a " +
                        "security-findings stamp and a tests one; a stamp has one data type."
            }
            branch.validationStamps.forEach { stamp ->
                val thresholds = stamp.findings ?: return@forEach
                // UNKNOWN is counted and shown, but never trips a threshold: one set at UNKNOWN
                // would read as a rule and never fire
                if (FindingSeverity.UNKNOWN in listOf(thresholds.warningLevel, thresholds.failedLevel)) {
                    problems += "Validation stamp ${stamp.name} of ${project.name}/${branch.name} has " +
                            "a threshold at UNKNOWN, which never trips."
                }
            }
            // The two promotion properties name other entities of the same branch, and a name
            // matching nothing there is a typo rather than a demonstration. The product accepts
            // such a name - it is exactly what the delivery map draws as an unresolved checkpoint,
            // see #1705 - but curated content must not carry one: nobody looking at the demo can
            // tell a deliberate one from a mistake.
            // A deleted stamp takes its runs with it, and an auto promotion naming it would name an
            // entity which is gone by the end of the reset
            val deletedStamps = branch.validationStamps.filter { it.deleted }.map { it.name }.toSet()
            branch.promotionLevels.forEach { promotionLevel ->
                promotionLevel.autoPromotion?.validationStamps?.filter { it in deletedStamps }?.forEach { stamp ->
                    problems += "Promotion level ${promotionLevel.name} of ${project.name}/${branch.name} is " +
                            "auto promoted by $stamp, which the dataset deletes."
                }
            }
            branch.promotionLevels.forEach { promotionLevel ->
                val where = "Promotion level ${promotionLevel.name} of ${project.name}/${branch.name}"
                promotionLevel.dependsOn.forEach { dependency ->
                    if (dependency == promotionLevel.name) {
                        problems += "$where requires itself."
                    } else if (dependency !in promotionLevels) {
                        problems += "$where requires $dependency, which the branch does not declare."
                    }
                }
                promotionLevel.autoPromotion?.let { autoPromotion ->
                    // The server treats an auto promotion naming nothing as absent -
                    // `AutoPromotionProperty.isEmpty` and the listener returns before promoting
                    // anything - so this is dead configuration rather than a hazard. Curated
                    // content must not carry it either way: it draws no edge and grants nothing,
                    // and a reader would take it for a rule that does.
                    if (autoPromotion.validationStamps.isEmpty() &&
                        autoPromotion.promotionLevels.isEmpty() &&
                        autoPromotion.include.isBlank()
                    ) {
                        problems += "$where is auto promoted by nothing at all."
                    }
                    listOf(
                        autoPromotion.validationStamps to validationStamps,
                        autoPromotion.promotionLevels to promotionLevels,
                    ).forEach { (named, declared) ->
                        named.filterNot { it in declared }.forEach { missing ->
                            problems += "$where is auto promoted by $missing, " +
                                    "which the branch does not declare."
                        }
                    }
                    // A pattern selecting nothing draws no aggregate checkpoint and grants the
                    // promotion the moment anything else it names is satisfied - it reads as
                    // configuration and behaves as none.
                    if (autoPromotion.include.isNotBlank() &&
                        validationStamps.none { autoPromotionSelectsStamp(it, autoPromotion) }
                    ) {
                        problems += "$where is auto promoted by validation stamps matching " +
                                "\"${autoPromotion.include}\", which selects none of the branch's."
                    }
                }
            }
            // The condition constrains the level immediately below in the branch's own order, so
            // the dataset's declaration order IS the configuration here
            val promotionOrder = branch.promotionLevels.map { it.name }
            branch.promotionLevels.forEachIndexed { index, promotionLevel ->
                if (!promotionLevel.requiresPreviousPromotion) return@forEachIndexed
                val where = "Promotion level ${promotionLevel.name} of ${project.name}/${branch.name}"
                if (index == 0) {
                    problems += "$where requires the previous promotion, but it is the first of the " +
                            "branch and has none: the condition constrains nothing and draws nothing."
                } else {
                    val previous = promotionOrder[index - 1]
                    // Decision 5 of #1710: a requires duplicating an unlocks is not drawn, so a demo
                    // showing the condition on a pair which auto promotes would show nothing at all
                    if (previous in promotionLevel.autoPromotion?.promotionLevels.orEmpty()) {
                        problems += "$where requires the previous promotion, $previous, which also " +
                                "auto promotes into it: the delivery map draws the unlocks only."
                    }
                }
            }
            val previousRequiredBy = branch.promotionLevels
                .filter { it.requiresPreviousPromotion }
                .mapNotNull { spec ->
                    promotionOrder.indexOf(spec.name).takeIf { it > 0 }
                        ?.let { spec.name to promotionOrder[it - 1] }
                }
                .toMap()
            val dependenciesOf = branch.promotionLevels.associate { it.name to it.dependsOn }
            // The condition is written with the names of stamps of the branch, and one naming nothing
            // there can never pass: every assisted build would be blocked for a reason nobody can fix
            branch.promotionLevels.forEach { promotionLevel ->
                promotionLevel.assistedBuildsRequire.forEach { stamp ->
                    if (stamp !in validationStamps || stamp in deletedStamps) {
                        problems += "Promotion level ${promotionLevel.name} of ${project.name}/${branch.name} " +
                                "requires $stamp of assisted builds, which the branch does not keep."
                    }
                }
            }
            // What a workflow promotes to is the workflow's to grant: the dataset granting it as well
            // would show it granted twice, or granted where the workflow was meant to fail (see
            // `WorkflowSpec`)
            val levelNames = branch.promotionLevels.map { it.name }.toSet()
            val grantedByWorkflows = branch.promotionLevels.flatMap { it.workflow?.promotions.orEmpty() }.toSet()
            branch.promotionLevels.forEach { promotionLevel ->
                val workflow = promotionLevel.workflow ?: return@forEach
                val where = "The workflow of ${promotionLevel.name} of ${project.name}/${branch.name}"
                // The server refuses the workflow as it is saved, after the reset
                workflow.nodes.filter { it.data.isMissingNode || it.data.isNull }.forEach { node ->
                    problems += "$where has a node ${node.id} without data, which Yontrack requires - " +
                            "`data: {}` when it has nothing to configure."
                }
                workflow.promotions.filter { it !in levelNames }.forEach { promotion ->
                    problems += "$where promotes to $promotion, which the branch does not declare."
                }
            }
            // The checks of the `http` channel as the subscription is saved, after the reset
            branch.promotionLevels.forEach { promotionLevel ->
                promotionLevel.httpCalls.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys.forEach { name ->
                    problems += "Promotion level ${promotionLevel.name} of ${project.name}/${branch.name} " +
                            "declares the HTTP call $name twice."
                }
                promotionLevel.httpCalls.forEach { call ->
                    checkHttpCall(
                        call = call,
                        where = "The HTTP call ${call.name} of ${promotionLevel.name} of ${project.name}/${branch.name}",
                        httpConfigurationNames = httpConfigurationNames,
                        problems = problems,
                    )
                }
            }
            branch.builds.forEach { build ->
                val where = "Build ${build.name} of ${project.name}/${branch.name}"
                build.promotionLevels.filter { it in grantedByWorkflows }.forEach { promotionLevel ->
                    problems += "$where is promoted to $promotionLevel, which only a workflow of the branch grants."
                }
            }
            val nonAgentStamps = branch.validationStamps.filter { it.nonAgentEvidence }.map { it.name }.toSet()
            branch.builds.forEach { build ->
                checkName(build.name, "Build")
                buildRefs += BuildRef(project.name, branch.name, build.name)
                // Promotions are granted in the order they are declared, and the server refuses one
                // whose dependencies are not already granted - so the order is load-bearing here in
                // the same way the order of the deployments is.
                val promoted = mutableListOf<String>()
                build.promotionLevels.forEach { promotionLevel ->
                    missingPromotionDependency(promoted, dependenciesOf[promotionLevel].orEmpty())
                        ?.let { missing ->
                            problems += "Build ${build.name} of ${project.name}/${branch.name} " +
                                    "is promoted to $promotionLevel before $missing, which it requires."
                        }
                    previousRequiredBy[promotionLevel]?.takeIf { it !in promoted }?.let { previous ->
                        problems += "Build ${build.name} of ${project.name}/${branch.name} " +
                                "is promoted to $promotionLevel before $previous, which comes " +
                                "before it on the branch."
                    }
                    promoted += promotionLevel
                }
                build.agent?.let { session ->
                    val where = "Build ${build.name} of ${project.name}/${branch.name}"
                    checkSession(session, where)
                    if (build.token != null) {
                        problems += "$where is created both through the token ${build.token} and by the " +
                                "agent ${session.agent}."
                    }
                    // Only the plain runs are handed over to a person: a test run or a scan goes through
                    // whoever created the build, and the server would refuse the agent's
                    (build.tests.map { it.validationStamp } + build.scans.map { it.validationStamp })
                        .filter { it in nonAgentStamps }
                        .forEach { stamp ->
                            problems += "$where posts a run of $stamp as the agent ${session.agent}, " +
                                    "and the stamp takes evidence from non-agents only."
                        }
                }
                if (build.token != null && !TOKEN_NAME.matches(build.token)) {
                    problems += "Build ${build.name} of ${project.name}/${branch.name} is created through " +
                            "the token \"${build.token}\"; a token name has letters, digits, dots, dashes " +
                            "or underscores only."
                }
                build.tampering?.let { tampering ->
                    val where = "Build ${build.name} of ${project.name}/${branch.name}"
                    // Without the switch the project is left out; without the requirement it would
                    // be seeded, and the reset would fail on the tampering, at its very end
                    if (DemoCapability.TRAIL_TAMPERING !in project.requires) {
                        problems += "$where tampers with its trail, but ${project.name} does not require " +
                                "${DemoCapability.TRAIL_TAMPERING.display}."
                    }
                    if (tampering.seq < 1) {
                        problems += "$where tampers with the entry ${tampering.seq} of its trail; entries " +
                                "are numbered from 1."
                    }
                    if (tampering.payload.isEmpty()) {
                        problems += "$where tampers with the entry ${tampering.seq} of its trail, and " +
                                "changes nothing in it."
                    }
                }
                build.validations.forEach { validation ->
                    val where = "The ${validation.validationStamp} validation of build ${build.name} of " +
                            "${project.name}/${branch.name}"
                    if (!isInitialStatus(validation.status)) {
                        problems += "$where is created ${validation.status}, which is only a status a run " +
                                "is given afterwards."
                    }
                    validation.statusChanges.fold(validation.status) { from, change ->
                        if (!statusChangeAllowed(from, change.status)) {
                            problems += "$where goes from $from to ${change.status}, which Yontrack does not allow."
                        }
                        change.status
                    }
                    validation.evidence.forEach { evidence ->
                        if (evidence.fileName.isBlank() || '/' in evidence.fileName || '\\' in evidence.fileName) {
                            problems += "$where attaches an evidence named \"${evidence.fileName}\"; " +
                                    "an evidence is named by a file name, not a path."
                        }
                        if (!MEDIA_TYPE.matches(evidence.mediaType)) {
                            problems += "$where attaches ${evidence.fileName} as \"${evidence.mediaType}\", " +
                                    "which is not a type/subtype media type."
                        }
                        if (!EvidenceFiles.exists(evidence.resource)) {
                            problems += "$where attaches ${evidence.fileName} from ${evidence.resource}, " +
                                    "which is not in the evidence files of the demo seed."
                        }
                    }
                }
                if (build.commits.isNotEmpty() && branch.scmBranch == null) {
                    problems += "Build ${build.name} of ${project.name}/${branch.name} declares " +
                            "commits, but the branch follows no SCM branch."
                }
                build.promotionLevels.forEach { promotionLevel ->
                    if (promotionLevel !in promotionLevels) {
                        problems += "Build ${build.name} of ${project.name}/${branch.name} " +
                                "is promoted to $promotionLevel, which the branch does not declare."
                    }
                }
                build.starts.forEach { start ->
                    if (start.validationStamp !in validationStamps) {
                        problems += "Build ${build.name} of ${project.name}/${branch.name} " +
                                "starts ${start.validationStamp}, which the branch does not declare."
                    }
                }
                build.validations.forEach { validation ->
                    if (validation.validationStamp !in validationStamps) {
                        problems += "Build ${build.name} of ${project.name}/${branch.name} " +
                                "is validated against ${validation.validationStamp}, " +
                                "which the branch does not declare."
                    } else if (validation.validationStamp in findingsStamps) {
                        // The server computes the status of a findings run from its report, and
                        // refuses one given a status and no report
                        problems += "Build ${build.name} of ${project.name}/${branch.name} " +
                                "is validated against ${validation.validationStamp} with a status, " +
                                "but it is a security-findings stamp: declare a scan instead."
                    } else if (validation.validationStamp in testsStamps) {
                        // A run with a status and no counts is invisible to the test readings, which
                        // is the only reason the stamp is a tests one
                        problems += "Build ${build.name} of ${project.name}/${branch.name} " +
                                "is validated against ${validation.validationStamp} with a status, " +
                                "but it is a tests stamp: declare a test run instead."
                    } else if (validation.data != null && validation.validationStamp !in dataStamps) {
                        problems += "The ${validation.validationStamp} validation of build ${build.name} of " +
                                "${project.name}/${branch.name} declares data, but the stamp has no data type."
                    }
                }
                build.repeatedRuns.forEach { repeated ->
                    val where = "The repeated ${repeated.validationStamp} runs of build ${build.name} of " +
                            "${project.name}/${branch.name}"
                    if (repeated.validationStamp !in validationStamps) {
                        problems += "$where name a validation stamp the branch does not declare."
                    } else if (repeated.validationStamp in findingsStamps || repeated.validationStamp in testsStamps) {
                        problems += "$where are given statuses, but the stamp computes its own."
                    }
                    if (repeated.statuses.isEmpty()) {
                        problems += "$where declare no run."
                    }
                }
                build.tests.forEach { run ->
                    val where = "The ${run.validationStamp} test run of build ${build.name} of " +
                            "${project.name}/${branch.name}"
                    if (run.validationStamp !in validationStamps) {
                        problems += "$where names a validation stamp the branch does not declare."
                    } else if (run.validationStamp !in testsStamps) {
                        problems += "$where is posted on a stamp which is not a tests one."
                    }
                    if (run.passed < 0 || run.skipped < 0 || run.failed < 0) {
                        problems += "$where counts a negative number of tests."
                    }
                }
                build.scans.forEach { scan ->
                    val where = "The ${scan.validationStamp} scan of build ${build.name} of " +
                            "${project.name}/${branch.name}"
                    if (scan.validationStamp !in validationStamps) {
                        problems += "$where names a validation stamp the branch does not declare."
                    } else if (scan.validationStamp !in findingsStamps) {
                        problems += "$where is posted on a stamp which is not a security-findings one."
                    }
                    // The server takes a blank component as none, and refuses one over 100 characters
                    if (scan.component != null && (scan.component.isBlank() || scan.component.trim().length > 100)) {
                        problems += "$where declares a component which is blank or longer than 100 characters."
                    }
                    scan.findings.forEach { finding ->
                        if (finding.externalId.isBlank() || finding.title.isBlank()) {
                            problems += "$where reports a finding without an external ID or a title."
                        }
                        // SARIF has no field for an expiry: the report would silently tell the
                        // server the acceptance never lapses
                        if (scan.format == ScanFormat.SARIF && finding.acceptance?.expiresInDays != null) {
                            problems += "$where is in SARIF, which has no field for the expiry of the " +
                                    "acceptance of ${finding.externalId}."
                        }
                    }
                }
            }
            // Yontrack orders the builds of a branch by creation ORDER, newest first: the
            // build created last is the one every view shows first, whatever creation time
            // it carries. A dataset declaring its builds newest first therefore reads
            // backwards everywhere - the pipeline timeline and the builds table alike.
            branch.builds.map { it.creation.resolve(reference) }
                .zipWithNext()
                .forEachIndexed { index, (previous, next) ->
                    if (next < previous) {
                        problems += "Builds of ${project.name}/${branch.name} must be declared " +
                                "oldest first: ${branch.builds[index + 1].name} is older than " +
                                "${branch.builds[index].name}."
                    }
                }
        }
    }

    // A project requiring a capability may be left out of the reset, and a link to one of its builds
    // would then point at nothing - from another project, that is: its own links go with it
    val optionalProjects = projects.filter { it.requires.isNotEmpty() }.map { it.name }.toSet()

    // Links and deployments point at builds by name, and are only resolvable once every
    // project has been walked.
    projects.forEach { project ->
        project.branches.forEach { branch ->
            branch.builds.forEach { build ->
                build.links.forEach { ref ->
                    if (ref.project in optionalProjects && ref.project != project.name) {
                        problems += "Build ${build.name} of ${project.name}/${branch.name} uses " +
                                "${ref.build} of ${ref.project}, which is left out of the reset on an " +
                                "instance which cannot offer what it requires."
                    }
                    if (ref.target !in buildRefs) {
                        problems += "Build ${build.name} of ${project.name}/${branch.name} " +
                                "uses ${ref.build} of ${ref.project}/${ref.branch}, " +
                                "which the dataset never creates."
                    }
                }
            }
        }
    }

    // A validation on promotion stamp names a promotion of another project, which a typo would make
    // a stamp the server never grants - silently, since nothing is wrong until a build should be validated
    val promotionsPerProject = projects.associate { project ->
        project.name to project.branches.flatMap { branch -> branch.promotionLevels.map { it.name } }.toSet()
    }
    projects.forEach { project ->
        project.branches.forEach { branch ->
            branch.validationStamps.forEach { stamp ->
                val onPromotion = stamp.onPromotion ?: return@forEach
                val where = "Validation stamp ${stamp.name} of ${project.name}/${branch.name}"
                val promotions = promotionsPerProject[onPromotion.project]
                if (promotions == null) {
                    problems += "$where is granted by a promotion of ${onPromotion.project}, " +
                            "which the dataset never creates."
                } else if (onPromotion.promotion !in promotions) {
                    problems += "$where is granted by the ${onPromotion.promotion} promotion of " +
                            "${onPromotion.project}, which none of its branches declares."
                }
                if (stamp.findings != null || stamp.tests || stamp.chml != null) {
                    problems += "$where is a validation on promotion stamp with another data type; " +
                            "a stamp has one data type."
                }
            }
        }
    }

    val projectNames = projects.map { it.name }.toSet()
    // A workflow deploying to a slot the dataset never creates fails at its first node, after the reset
    val slotKeys = environments.flatMap { environment ->
        environment.slots.map { Triple(environment.name, it.project, it.qualifier) }
    }.toSet()
    projects.forEach { project ->
        project.branches.forEach { branch ->
            branch.promotionLevels.forEach { promotionLevel ->
                promotionLevel.workflow?.deploymentSlots?.forEach { (environment, qualifier) ->
                    if (Triple(environment, project.name, qualifier) !in slotKeys) {
                        problems += "The workflow of ${promotionLevel.name} of ${project.name}/${branch.name} " +
                                "deploys to the $environment/${project.name}" +
                                (qualifier.takeIf { it.isNotBlank() }?.let { " [$it]" } ?: "") +
                                " slot, which the dataset never creates."
                    }
                }
            }
        }
    }
    environments.forEach { environment ->
        checkName(environment.name, "Environment")
        environment.slots
            .groupBy { it.project to it.qualifier }
            .filterValues { it.size > 1 }
            .keys
            .forEach { (project, qualifier) ->
                // The server refuses the second one - ENV_SLOTS is unique on the three - and the
                // seed would stop half way through, leaving the demo deleted and not rebuilt.
                problems += "The ${environment.name} environment declares the $project slot" +
                        (qualifier.takeIf { it.isNotBlank() }?.let { " [$it]" } ?: "") +
                        " more than once."
            }
        environment.slots.forEach { slot ->
            if (slot.project !in projectNames) {
                problems += "The ${environment.name} environment has a slot for ${slot.project}, " +
                        "which the dataset never creates."
            }
            slot.admissionRules.forEach { rule ->
                if (!ADMISSION_RULE_NAME.matches(rule.name)) {
                    problems += "The ${environment.name}/${slot.project} slot names an admission " +
                            "rule \"${rule.name}\"; a rule name starts with a letter and then has " +
                            "letters, digits or dashes only."
                }
            }
            slot.workflows.forEach { workflow ->
                if (workflow.trigger !in SLOT_WORKFLOW_TRIGGERS) {
                    problems += "The ${environment.name}/${slot.project} slot has a workflow on " +
                            "\"${workflow.trigger}\", which is not one of $SLOT_WORKFLOW_TRIGGERS."
                }
            }
        }
    }

    // A deployment the server would refuse is the expensive kind of mistake: the demo would be
    // deleted, rebuilt, and left with an empty slot. The two rules checkable from the dataset
    // alone are checked here. The `environment` rule is not - it depends on what is deployed at
    // that point in the sequence, which is the server's own reading of its own state.
    val builds = projects.flatMap { project ->
        project.branches.flatMap { branch ->
            branch.builds.map { BuildRef(project.name, branch.name, it.name) to it }
        }
    }.toMap()
    deployments.forEach { deployment ->
        val ref = deployment.build
        val environment = environments.find { it.name == deployment.environment }
        // Matched on the qualifier too: two slots of the same project in the same environment are
        // two different slots, and deploying to the wrong one is exactly the mistake this catches.
        val slot = environment?.slots?.find {
            it.project == ref.project && it.qualifier == deployment.qualifier
        }
        when {
            environment == null ->
                problems += "A deployment names the ${deployment.environment} environment, " +
                        "which the dataset never creates."

            slot == null ->
                problems += "A deployment puts a ${ref.project} build in ${deployment.environment}" +
                        (deployment.qualifier.takeIf { it.isNotBlank() }?.let { " [$it]" } ?: "") +
                        ", which has no slot for that project and qualifier."

            ref !in buildRefs ->
                problems += "The ${deployment.environment} environment deploys ${ref.build} of " +
                        "${ref.project}/${ref.branch}, which the dataset never creates."

            // A deployment left as a candidate is the one case where the rules are ALLOWED to
            // refuse the build: being blocked is what the dataset is asking for (#1792). The
            // checks below say "the server would accept this deployment", which is a question
            // about starting one, and nothing starts here.
            deployment.stopAt == DeploymentStop.CANDIDATE || deployment.stopAt == DeploymentStop.CANCELLED -> Unit

            else -> {
                val build = builds.getValue(ref)
                val overridden = deployment.overrides.map { it.rule }.toSet()
                slot.admissionRules.filter { it.name !in overridden }.forEach { rule ->
                    // Nothing in the dataset answers an approval: unless it is overridden, a manual
                    // rule leaves the deployment a candidate whatever it was asked to be
                    if (rule.ruleId == SlotAdmissionRules.MANUAL) {
                        problems += "The ${deployment.environment}/${ref.project} slot waits for the " +
                                "approval ${rule.name}, and ${ref.build} is deployed past it without " +
                                "overriding it."
                    }
                    val required = rule.config["promotion"] as? String
                    if (rule.ruleId == SlotAdmissionRules.PROMOTION && required != null &&
                        required !in build.promotionLevels
                    ) {
                        problems += "The ${deployment.environment}/${ref.project} slot only admits " +
                                "builds promoted to $required, and ${ref.build} of ${ref.branch} " +
                                "is not."
                    }
                    if (rule.ruleId == SlotAdmissionRules.BRANCH_PATTERN && !branchIncludedByPattern(ref.branch, rule.config)) {
                        problems += "The ${deployment.environment}/${ref.project} slot admits no " +
                                "build of ${ref.branch}, and ${ref.build} is one."
                    }
                    val version = build.release ?: build.name
                    if (rule.ruleId == SlotAdmissionRules.VERSION_PATTERN && !versionIncludedByPattern(version, rule.config)) {
                        problems += "The ${deployment.environment}/${ref.project} slot admits no " +
                                "version $version, which is ${ref.build}'s."
                    }
                }
            }
        }
    }

    deployments.forEach { deployment ->
        val ref = deployment.build
        val slot = environments.find { it.name == deployment.environment }
            ?.slots?.find { it.project == ref.project && it.qualifier == deployment.qualifier }
            ?: return@forEach
        deployment.agent?.let { session ->
            val where = "A deployment of ${ref.build} on ${deployment.environment}/${ref.project}"
            checkSession(session, where)
            if (!slot.agentsAdmitted) {
                problems += "$where is run by the agent ${session.agent}, and the slot does not admit agents."
            }
            // An agent never answers an approval - nor overrides one, which the agent policy denies too
            if (deployment.overrides.isNotEmpty()) {
                problems += "$where is run by the agent ${session.agent}, and overrides admission rules, " +
                        "which an agent may not."
            }
        }
        deployment.overrides.forEach { override ->
            if (slot.admissionRules.none { it.name == override.rule }) {
                problems += "A deployment of ${ref.build} on ${deployment.environment}/${ref.project} " +
                        "overrides the admission rule ${override.rule}, which the slot does not have."
            }
        }
        if (deployment.overrides.isNotEmpty() &&
            (deployment.stopAt == DeploymentStop.CANDIDATE || deployment.stopAt == DeploymentStop.CANCELLED)
        ) {
            problems += "A deployment of ${ref.build} on ${deployment.environment}/${ref.project} " +
                    "overrides admission rules, and never starts: an override is for a deployment which does."
        }
    }

    // The server refuses a deployment dated before its build, and a pipeline starting before the
    // latest start of its slot - and a deployment at the reset is the latest start there is. So on
    // one slot the dated deployments come first, in the order of their dates.
    deployments.groupBy { Triple(it.environment, it.build.project, it.qualifier) }
        .forEach { (slot, slotDeployments) ->
            val (environment, project, qualifier) = slot
            val where = "the $environment/$project" +
                    (qualifier.takeIf { it.isNotBlank() }?.let { " [$it]" } ?: "") + " slot"
            var latest: LocalDateTime? = null
            var atTheReset = false
            slotDeployments.forEach { deployment ->
                val ref = deployment.build
                val at = deployment.at?.resolve(reference)
                if (at == null) {
                    atTheReset = true
                } else {
                    if (atTheReset) {
                        problems += "A deployment of ${ref.build} on $where is dated, and follows a " +
                                "deployment at the reset: the server refuses a start before the latest one."
                    }
                    latest?.takeIf { at < it }?.let {
                        problems += "A deployment of ${ref.build} on $where is dated before the " +
                                "deployment declared before it: the server refuses a start before the latest one."
                    }
                    latest = at
                    builds[ref]?.creation?.resolve(reference)?.takeIf { at < it }?.let {
                        problems += "A deployment of ${ref.build} on $where is dated before the " +
                                "creation of the build."
                    }
                }
            }
        }

    // Estates name labels, a marker and readings, all of which the server checks by name
    val estateNames = mutableSetOf<String>()
    val environmentNames = environments.map { it.name }.toSet()
    estates.forEach { estate ->
        val where = "Estate \"${estate.name}\""
        if (estate.name.isBlank() || estate.name.length > 100) {
            problems += "$where needs a name of 1 to 100 characters."
        }
        if (!estateNames.add(estate.name)) {
            problems += "The dataset declares the estate \"${estate.name}\" twice."
        }
        if (estate.labels.isEmpty()) {
            problems += "$where selects its projects by no label at all."
        }
        estate.labels.filterNot { it in labelDisplays }.forEach { label ->
            problems += "$where selects the projects carrying the $label label, which the dataset never creates."
        }
        // An estate of no project shows an empty column nowhere, which reads as a defect
        val selected = projects.filter { project -> project.labels.containsAll(estate.labels) }
        if (estate.labels.isNotEmpty() && selected.isEmpty()) {
            problems += "$where selects no project of the dataset."
        }
        when (val marker = estate.marker) {
            null -> Unit
            is EstateMarkerSpec.Promotion -> if (selected.none { project ->
                    project.branches.any { branch -> branch.promotionLevels.any { it.name == marker.level } }
                }) {
                problems += "$where reads up to ${marker.level}, which none of its projects declares."
            }

            is EstateMarkerSpec.Environment -> if (marker.environment !in environmentNames) {
                problems += "$where reads up to the ${marker.environment} environment, which the dataset never creates."
            }
        }
        estate.readings.groupingBy { it.key }.eachCount().forEach { (key, count) ->
            if (key !in ReadingKeys.ALL) {
                problems += "$where configures the reading $key, which does not exist."
            }
            if (count > 1) {
                problems += "$where configures the reading $key more than once."
            }
        }
        estate.readings.forEach { reading ->
            if (reading.windowDays != null && reading.windowDays <= 0) {
                problems += "$where reads ${reading.key} over a window of ${reading.windowDays} days."
            }
        }
        // The server's own checks of the security fields, before anything is deleted
        val security = estate.security
        if (security.freshnessDays != null && security.freshnessDays <= 0) {
            problems += "$where keeps its security scans fresh for ${security.freshnessDays} days."
        }
        if (security.criticalTargetDays != null && security.criticalTargetDays < 0) {
            problems += "$where gives its CRITICAL findings a target of ${security.criticalTargetDays} days."
        }
        if (security.highTargetDays != null && security.highTargetDays < 0) {
            problems += "$where gives its HIGH findings a target of ${security.highTargetDays} days."
        }
        if (security.expectedKinds.size != security.expectedKinds.toSet().size) {
            problems += "$where expects the same kind of scan more than once."
        }
    }

    // The dashboards last: their configurable widgets name what the projects declare. The server
    // checks none of the values of a widget - a value naming nothing is a notice in its cell - so
    // this is the only place where a typo is caught.
    val dashboardUuids = mutableSetOf<String>()
    val dashboardNames = mutableSetOf<String>()
    val widgetDefinitionNames = mutableSetOf<String>()
    dashboards.forEach { dashboard ->
        if (!dashboardUuids.add(dashboard.uuid)) {
            problems += "The dataset declares two dashboards under the UUID ${dashboard.uuid}."
        }
        if (!dashboardNames.add(dashboard.name)) {
            problems += "The dataset declares the dashboard ${dashboard.name} twice, and Yontrack refuses " +
                    "a second shared dashboard of the same name."
        }
        dashboard.widgetDefinitions.forEach { definition ->
            if (definition.name.isBlank()) {
                problems += "A widget definition of the dashboard ${dashboard.name} needs a name."
            } else if (!widgetDefinitionNames.add(definition.name)) {
                problems += "The dataset declares the widget definition \"${definition.name}\" twice: a shared " +
                        "definition is found by its name, and the second one would overwrite the first."
            }
            if (definition.variables.map { it.name }.toSet().size != definition.variables.size) {
                problems += "The widget definition \"${definition.name}\" declares a variable twice."
            }
            definition.variables.filter { it.type.entity && it.targets == null }.forEach { variable ->
                problems += "The variable ${variable.name} of the widget definition \"${definition.name}\" is " +
                        "an entity, and names no variable of the query to receive it."
            }
        }
        dashboard.widgets.filter { it.key == CONFIGURABLE_WIDGET_KEY }.forEach { widget ->
            val name = widget.config.getTextField("definition")
            val definition = dashboard.widgetDefinitions.find { it.name == name }
            if (definition == null) {
                problems += "A configurable widget of the dashboard ${dashboard.name} names the widget " +
                        "definition \"$name\", which the dashboard does not declare."
                return@forEach
            }
            val where = "The widget \"${definition.name}\" of the dashboard ${dashboard.name}"
            val values = widget.config.path("variables")
            val given = values.properties().map { it.key }.toSet()
            val declared = definition.variables.map { it.name }.toSet()
            (declared - given).forEach { variable ->
                problems += "$where gives no value to the variable $variable of its definition: a widget holds " +
                        "an entry per variable, null when it has no value."
            }
            (given - declared).forEach { variable ->
                problems += "$where gives a value to $variable, which its definition does not declare."
            }
            definition.variables.filter { it.name in given }.forEach { variable ->
                val value = values.path(variable.name)
                val what = "$where gives the variable ${variable.name}"
                if (value.isNull) {
                    if (variable.required) {
                        problems += "$what no value, and it is required."
                    }
                    return@forEach
                }
                when (variable.type) {
                    DemoWidgetVariableType.STRING ->
                        if (!value.isString) problems += "$what the value $value, which is not a text."

                    DemoWidgetVariableType.NUMBER ->
                        if (!value.isNumber) problems += "$what the value $value, which is not a number."

                    DemoWidgetVariableType.BOOLEAN ->
                        if (!value.isBoolean) problems += "$what the value $value, which is not a boolean."

                    else -> {
                        // An entity, by names. Exactly the parts its type has: the form of the widget
                        // would write no other, and the display refuses a value of another shape.
                        val parts = when (variable.type) {
                            DemoWidgetVariableType.PROJECT -> setOf("project")
                            DemoWidgetVariableType.BRANCH -> setOf("project", "branch")
                            else -> setOf("project", "branch", "name")
                        }
                        val valueParts = if (value.isObject) value.properties().map { it.key }.toSet() else emptySet()
                        if (valueParts != parts) {
                            problems += "$what the value $value: a ${variable.type} is an object of $parts."
                            return@forEach
                        }
                        val projectName = value.getTextField("project")
                        val project = projects.find { it.name == projectName }
                        if (project == null) {
                            problems += "$what the project $projectName, which the dataset never creates."
                            return@forEach
                        }
                        if (project.requires.isNotEmpty()) {
                            problems += "$what the project $projectName, which is left out on an instance " +
                                    "without ${project.requires.joinToString(", ") { it.display }}."
                        }
                        if (variable.type == DemoWidgetVariableType.PROJECT) return@forEach
                        val branchName = value.getTextField("branch")
                        val branch = project.branches.find { it.name == branchName }
                        if (branch == null) {
                            problems += "$what the branch $projectName/$branchName, which the dataset never creates."
                            return@forEach
                        }
                        val entityName = value.getTextField("name")
                        if (variable.type == DemoWidgetVariableType.PROMOTION_LEVEL &&
                            branch.promotionLevels.none { it.name == entityName }
                        ) {
                            problems += "$what the promotion level $entityName, which $projectName/$branchName " +
                                    "does not declare."
                        }
                        if (variable.type == DemoWidgetVariableType.VALIDATION_STAMP &&
                            branch.validationStamps.none { it.name == entityName && !it.deleted }
                        ) {
                            problems += "$what the validation stamp $entityName, which $projectName/$branchName " +
                                    "does not declare."
                        }
                    }
                }
            }
        }
    }

    require(problems.isEmpty()) {
        "The demo dataset is not valid, and nothing was deleted:\n" +
                problems.joinToString("\n") { "- $it" }
    }
}

/**
 * What the `http` channel checks of its configuration as a subscription is saved - `HttpNotificationChannel`
 * on the server side - and what the seed needs of a call to wait for it.
 */
private fun checkHttpCall(
    call: HttpCallSpec,
    where: String,
    httpConfigurationNames: Set<String>,
    problems: MutableList<String>,
) {
    if (call.config !in httpConfigurationNames) {
        problems += "$where names the HTTP configuration ${call.config}, which the dataset does not declare."
    }
    if (call.method !in HttpCallSpec.METHODS) {
        problems += "$where is a ${call.method}; the channel calls with ${HttpCallSpec.METHODS.joinToString(", ")}."
    }
    if (call.method == "GET" && call.body != null) {
        problems += "$where sends a body with a GET."
    }
    if (call.method == "GET" && call.statusUrl != null) {
        problems += "$where has a status URL on a GET, which polls its own URL."
    }
    if ((call.statusUrl != null || call.failureCondition != null) && call.successCondition.isNullOrBlank()) {
        problems += "$where has a status URL or a failure condition, and no success condition to wait for."
    }
    if (call.intervalSeconds < HttpCallSpec.MIN_INTERVAL_SECONDS) {
        problems += "$where polls every ${call.intervalSeconds} s; the channel polls every " +
                "${HttpCallSpec.MIN_INTERVAL_SECONDS} s at least."
    }
    if (call.timeoutSeconds < call.intervalSeconds) {
        problems += "$where times out after ${call.timeoutSeconds} s, before its first poll."
    }
}

/**
 * What Yontrack accepts as an entity name — `NameDescription.NAME` on the server side.
 * Repeated here rather than depended on: this module talks to Yontrack over its API, not
 * over its model classes.
 */
private val ENTITY_NAME = Regex("[A-Za-z0-9._-]+")

/**
 * What the mock issue service reads out of a commit message — `MockSCMExtension.issueRegex`
 * on the server side. An issue keyed anything else is one no commit is ever linked to, and
 * an issues section that silently stays empty.
 */
private val ISSUE_KEY = Regex("[A-Z]+-\\d+")

/**
 * What the dataset names its tokens by. The server takes any name; the dataset keeps to the names
 * of its entities, because the name is what the trail shows as the actor, `token:<name>`.
 */
private val TOKEN_NAME = Regex("[A-Za-z0-9._-]+")

/**
 * What the server accepts as the slug of an agent - `AgentService` on the server side.
 */
private val AGENT_SLUG = Regex("[a-z0-9-]{1,32}")

/**
 * A redirect URI the authorization server of the MCP server registers (#2314): an `https` URL, or a
 * loopback `http` one
 */
private val MCP_REDIRECT_URI = Regex("https://[^\\s]+|http://(localhost|127\\.0\\.0\\.1)(:\\d+)?(/[^\\s]*)?")

/**
 * Whether [link] is an absolute `https` URL, which is what the server keeps of an agent session link.
 */
private fun isAbsoluteHttps(link: String): Boolean =
    try {
        val uri = java.net.URI(link)
        uri.isAbsolute && uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
    } catch (_: Exception) {
        false
    }

/**
 * A `type/subtype` media type, without parameters - what the server keeps of a declared one.
 */
private val MEDIA_TYPE = Regex("[a-z0-9][a-z0-9.+-]*/[a-z0-9][a-z0-9.+-]*")

/**
 * The write tools of the MCP server (#2304)
 */
private val AGENT_WRITE_TOOLS = setOf(
    "create_project", "create_branch", "create_build", "create_validation_stamp",
    "create_validation_run", "create_promotion_level", "promote_build", "set_build_links",
)
