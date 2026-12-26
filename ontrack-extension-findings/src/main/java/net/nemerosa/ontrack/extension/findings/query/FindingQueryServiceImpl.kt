package net.nemerosa.ontrack.extension.findings.query

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.findings.history.FindingHistoryComputation
import net.nemerosa.ontrack.extension.findings.model.Finding
import net.nemerosa.ontrack.extension.findings.model.FindingExposurePeriod
import net.nemerosa.ontrack.extension.findings.model.FindingAcceptance
import net.nemerosa.ontrack.extension.findings.model.FindingExposureState
import net.nemerosa.ontrack.extension.findings.model.FindingObservation
import net.nemerosa.ontrack.extension.findings.model.FindingSeverity
import net.nemerosa.ontrack.extension.findings.model.FindingState
import net.nemerosa.ontrack.extension.findings.model.RankedFinding
import net.nemerosa.ontrack.extension.findings.repository.FindingRepository
import net.nemerosa.ontrack.extension.findings.security.ProjectFindingsView
import net.nemerosa.ontrack.extension.findings.state.FindingStateService
import net.nemerosa.ontrack.extension.findings.validation.FindingsValidationDataType
import net.nemerosa.ontrack.extension.findings.validation.FindingsValidationDataTypeData
import net.nemerosa.ontrack.model.pagination.PaginatedList
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.BuildDisplayNameService
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.structure.StructureService
import net.nemerosa.ontrack.model.structure.ValidationRun
import net.nemerosa.ontrack.model.structure.ValidationStamp
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.LocalDate
import kotlin.jvm.optionals.getOrNull

@Service
@Transactional(readOnly = true)
class FindingQueryServiceImpl(
    private val structureService: StructureService,
    private val securityService: SecurityService,
    private val findingRepository: FindingRepository,
    private val findingStateService: FindingStateService,
    private val buildDisplayNameService: BuildDisplayNameService,
) : FindingQueryService {

    override fun getProjectFindings(
        project: Project,
        filter: FindingFilter,
        offset: Int,
        size: Int,
        sort: FindingSort,
        date: LocalDate,
    ): PaginatedList<Finding> {
        val componentCriterion = FindingComponentCriterion.of(filter.component, filter.noComponent)
        if (!canSeeFindings(project.id())) return PaginatedList.empty()

        var findings = if (filter.scanner.isNullOrBlank()) {
            findingRepository.findFindingsByProject(project.id())
        } else {
            findingRepository.findFindingsByProjectAndScanner(project.id(), filter.scanner)
        }
        findings = findings.filter { finding ->
            (filter.severity == null || finding.maxSeverity == filter.severity) &&
                    (filter.kind == null || finding.kind == filter.kind)
        }
        // Components of all the observations of the findings, whatever their branch
        if (componentCriterion != null) {
            val components = findingRepository.findComponentsByProject(
                project.id(),
                findingStateService.getDisabledBranchIds(project),
            )
            findings = findings.filter { finding ->
                componentCriterion.matches(components[finding.id].orEmpty())
            }
        }

        var filterBranch: Branch? = null
        if (!filter.branch.isNullOrBlank()) {
            val branch = structureService.findBranchByName(project.name, filter.branch).getOrNull()
                ?: return page(emptyList(), offset, size)
            filterBranch = branch
            // On a given branch, the state is the one on this branch, whether it counts for the
            // project or not
            val exposures = findingRepository.findExposuresByBranch(branch.id()).groupBy { it.findingId }
            findings = findings.filter { finding ->
                val branchExposures = exposures[finding.id]
                branchExposures != null && (
                        filter.state == null ||
                                FindingState.of(FindingExposureState.of(branchExposures.map { it.stateOn(date) })) == filter.state
                        )
            }
        } else {
            // A finding exposed only on branches which do not count has no state, and is not listed
            val states = findingStateService.getFindingStates(project, findings, date)
            findings = findings.filter { finding ->
                val state = states[finding.id]
                state != null && (filter.state == null || state == filter.state)
            }
        }

        val exposedFor = when (sort) {
            FindingSort.DEFAULT -> emptyMap()
            FindingSort.EXPOSED_FOR -> loadExposedFor(
                findingIds = findings.map { it.id },
                branchIds = periodBranchIds(project, filterBranch),
                date = date,
            )
        }
        return page(findings.sortedWith(sort.comparator(exposedFor)), offset, size)
    }

    override fun getFindingsExposedFor(
        findings: Collection<Finding>,
        branch: String?,
        date: LocalDate,
    ): Map<Int, FindingExposedForView> {
        val now = Time.now
        val branches = mutableMapOf<Int, Branch>()
        val stamps = mutableMapOf<Int, ValidationStamp>()
        return findings.groupBy { it.projectId }.flatMap { (projectId, projectFindings) ->
            val project = visibleProject(projectId) ?: return@flatMap emptyList()
            val branchIds = if (branch.isNullOrBlank()) {
                periodBranchIds(project, null)
            } else {
                // A branch the project does not have: no period counts
                structureService.findBranchByName(project.name, branch).getOrNull()
                    ?.let { periodBranchIds(project, it) }
                    ?: emptySet()
            }
            loadExposedFor(projectFindings.map { it.id }, branchIds, date).map { (findingId, exposedFor) ->
                val ongoing = exposedFor.ongoing
                findingId to FindingExposedForView(
                    exposedFor = exposedFor,
                    branch = ongoing?.let {
                        branches.getOrPut(it.branchId) { structureService.getBranch(ID.of(it.branchId)) }
                    },
                    validationStamp = ongoing?.let {
                        stamps.getOrPut(it.validationStampId) {
                            structureService.getValidationStamp(ID.of(it.validationStampId))
                        }
                    },
                    ongoingSeconds = ongoing?.let { Duration.between(it.startedAt, now).seconds.coerceAtLeast(0) },
                    lastEpisodeSeconds = exposedFor.lastEpisode?.duration(now)?.seconds,
                )
            }
        }.toMap()
    }

    /**
     * IDs of the branches whose periods say how long a finding has been exposed: the given branch
     * only, or, with none, the branches which count toward the state of the findings in the project.
     */
    private fun periodBranchIds(project: Project, branch: Branch?): Set<Int> =
        branch?.let { setOf(it.id()) } ?: findingStateService.getCountingBranchIds(project)

    /**
     * How long some findings of a project have been exposed on some of its branches, their
     * periods and their exposures loaded in one query each.
     *
     * @param branchIds IDs of the branches whose periods count
     */
    private fun loadExposedFor(
        findingIds: Collection<Int>,
        branchIds: Set<Int>,
        date: LocalDate,
    ): Map<Int, FindingExposedFor> {
        if (findingIds.isEmpty()) return emptyMap()
        val periods = findingRepository.findExposurePeriodsByFindings(findingIds)
            .filter { it.branchId in branchIds }
            .groupBy { it.findingId }
        val exposures = findingRepository.findExposuresByFindings(periods.keys)
            .groupBy { it.findingId }
        return findingIds.associateWith { findingId ->
            FindingExposedFor.of(periods[findingId] ?: emptyList(), exposures[findingId] ?: emptyList(), date)
        }
    }

    override fun getFindingsComponents(findings: Collection<Finding>): Map<Int, List<String>> =
        findings.groupBy { it.projectId }.flatMap { (projectId, projectFindings) ->
            val project = visibleProject(projectId)
            if (project != null) {
                findingRepository.findComponentsByFindings(
                    findingIds = projectFindings.map { it.id },
                    excludedBranchIds = findingStateService.getDisabledBranchIds(project),
                ).toList()
            } else {
                emptyList()
            }
        }.toMap()

    override fun getProjectFindingComponents(project: Project): List<String> =
        if (canSeeFindings(project.id())) {
            findingRepository.findComponentsByProject(project.id(), findingStateService.getDisabledBranchIds(project))
                .values.flatten().distinct().sorted()
        } else {
            emptyList()
        }

    override fun getProjectFindingsSummary(project: Project, date: LocalDate): FindingsSummary? {
        if (!canSeeFindings(project.id())) return null
        val allFindings = findingRepository.findFindingsByProject(project.id())
        val states = findingStateService.getFindingStates(project, allFindings, date)
        // A finding exposed only on branches which do not count has no state, and is not counted
        // for the project
        val findings = allFindings.filter { it.id in states }
        val byId = allFindings.associateBy { it.id }
        // Exposure per branch: open on a branch when exposed there for one of its stamps at least,
        // as the filter on a branch gives it - whether the finding has a state in the project or not
        val disabledBranches = findingStateService.getDisabledBranchIds(project)
        val exposures = if (allFindings.isEmpty()) {
            emptyList()
        } else {
            findingRepository.findExposuresByFindings(allFindings.map { it.id })
                .filter { it.branchId !in disabledBranches }
        }
        val countingBranches = findingStateService.getCountingBranchIds(project)
        // Listed somewhere: with a state in the project, or on one of its enabled branches
        val exposed = exposures.map { it.findingId }.toSet()
        val listed = allFindings.filter { it.id in states || it.id in exposed }
        val branches = exposures
            .groupBy { it.branchId }
            .map { (branchId, branchExposures) ->
                val open = branchExposures.groupBy { it.findingId }
                    .filterValues { findingExposures ->
                        FindingExposureState.of(findingExposures.map { it.stateOn(date) }) == FindingExposureState.EXPOSED
                    }
                    .keys
                    .mapNotNull { byId[it] }
                FindingsBranchSummary(
                    branch = structureService.getBranch(ID.of(branchId)),
                    open = severityCounts(open),
                    counting = branchId in countingBranches,
                )
            }
            .sortedWith(branchSummaryOrder)
        return FindingsSummary(
            open = severityCounts(findings.filter { states[it.id] == FindingState.OPEN }),
            acceptedCount = findings.count { states[it.id] == FindingState.ACCEPTED },
            resolvedCount = findings.count { states[it.id] == FindingState.RESOLVED },
            branches = branches,
            scanners = listed.map { it.scanner }.distinct().sorted(),
        )
    }

    override fun getBranchFindingsSummary(branch: Branch, date: LocalDate): BranchFindingsSummary? {
        if (!canSeeFindings(branch.project.id())) return null
        // State on the branch: its exposure rolled up over its stamps, as the filter on a branch gives it
        val states = findingRepository.findExposuresByBranch(branch.id())
            .groupBy { it.findingId }
            .mapValues { (_, exposures) -> FindingExposureState.of(exposures.map { it.stateOn(date) }) }
        val exposed = states.filterValues { it == FindingExposureState.EXPOSED }.keys
        val open = if (exposed.isEmpty()) emptyList() else findingRepository.findFindingsByIds(exposed)
        return BranchFindingsSummary(
            open = severityCounts(open),
            acceptedCount = states.values.count { it == FindingExposureState.ACCEPTED },
            resolvedCount = states.values.count { it == FindingExposureState.RESOLVED },
        )
    }

    private fun severityCounts(findings: Collection<Finding>): Map<FindingSeverity, Int> {
        val counts = findings.groupingBy { it.maxSeverity }.eachCount()
        return FindingSeverity.entries.associateWith { counts[it] ?: 0 }
    }

    override fun getFindingsByExternalId(externalId: String, projectIds: Collection<Int>?): List<Finding> {
        val findings = findingRepository.findFindingsByExternalId(externalId, projectIds)
        val projects = findings.map { it.projectId }.distinct()
            .mapNotNull { projectId -> visibleProject(projectId) }
            .associateBy { it.id() }
        // A finding exposed only on branches which do not count has no state, and is not listed
        val listed = findings.groupBy { it.projectId }.flatMap { (projectId, projectFindings) ->
            projects[projectId]?.let { project ->
                val states = findingStateService.getFindingStates(project, projectFindings)
                projectFindings.filter { it.id in states }
            } ?: emptyList()
        }
        return listed
            .sortedWith(
                compareBy<Finding> { projects.getValue(it.projectId).name }
                    .thenBy { it.scanner }
                    .thenBy { it.location }
            )
    }

    override fun getRankedFindings(projectIds: Collection<Int>, size: Int, date: LocalDate): List<RankedFinding> {
        val countingBranchIds = countingBranchIds(projectIds)
        if (countingBranchIds.isEmpty()) return emptyList()
        return findingRepository.findRankedFindings(
            countingBranchIds = countingBranchIds,
            date = date,
            size = size.coerceIn(0, FindingQueryService.MAX_RANKED_FINDINGS),
        )
    }

    override fun getSearchedFindings(
        projectIds: Collection<Int>,
        text: String,
        size: Int,
        date: LocalDate,
    ): List<RankedFinding> {
        val searched = text.trim()
        if (searched.isEmpty()) return emptyList()
        val countingBranchIds = countingBranchIds(projectIds)
        if (countingBranchIds.isEmpty()) return emptyList()
        return findingRepository.findSearchedFindings(
            countingBranchIds = countingBranchIds,
            text = searched,
            date = date,
            size = size.coerceIn(0, FindingQueryService.MAX_RANKED_FINDINGS),
        )
    }

    override fun getSearchedFindingsAcrossProjects(text: String, size: Int, date: LocalDate): List<RankedFinding> {
        val searched = text.trim()
        if (searched.isEmpty()) return emptyList()
        return getSearchedFindings(
            projectIds = findingRepository.findProjectIdsByExternalIdContaining(searched),
            text = searched,
            size = size,
            date = date,
        )
    }

    /**
     * The branches which count toward the state of the findings, for each of the projects whose
     * findings the user can see, by project ID.
     */
    private fun countingBranchIds(projectIds: Collection<Int>): Map<Int, Set<Int>> =
        projectIds.distinct()
            .mapNotNull { projectId -> visibleProject(projectId) }
            .associate { project -> project.id() to findingStateService.getCountingBranchIds(project) }

    override fun findFindingById(id: Int): Finding? =
        findingRepository.findFindingById(id)?.takeIf { canSeeFindings(it.projectId) }

    override fun getValidationRunFindings(run: ValidationRun): List<FindingObservationView> {
        if (!canSeeFindings(run.project.id())) return emptyList()
        val observations = findingRepository.findObservationsByValidationRun(run.id())
        if (observations.isEmpty()) return emptyList()
        val findings = findingRepository.findFindingsByIds(observations.map { it.findingId }.distinct())
            .associateBy { it.id }
        return observations
            .mapNotNull { observation ->
                findings[observation.findingId]?.let { finding ->
                    FindingObservationView(
                        observation = observation,
                        finding = finding,
                        validationRun = run,
                    )
                }
            }
            .sortedWith(
                compareBy<FindingObservationView> { it.observation.severity.ordinal }
                    .thenBy { it.finding.externalId }
                    .thenBy { it.finding.location }
            )
    }

    override fun getBuildFindingsScans(build: Build): BuildFindingsScans? {
        if (!canSeeFindings(build.project.id())) return null
        val dataTypeId = FindingsValidationDataType::class.java.name
        val latest = findingRepository.findLatestScanRuns(build.id(), dataTypeId)
        if (latest.isEmpty()) return null
        val kinds = latest.associate { it.validationRunId to it.kind }
        val runs = latest.map { structureService.getValidationRun(ID.of(it.validationRunId)) }
            .sortedWith(compareBy<ValidationRun> { it.validationStamp.name }.thenBy { it.validationStamp.id() })
        val previous = findingRepository.findPreviousScanRuns(build.id(), latest.map { it.validationStampId }, dataTypeId)
            .associateBy { it.validationStampId }
        val observations = findingRepository.findObservationsByValidationRuns(
            latest.map { it.validationRunId } + previous.values.map { it.validationRunId }
        ).groupBy { it.validationRunId }
        val currentObservations = runs.flatMap { observations[it.id()] ?: emptyList() }
        val findings = findingRepository.findFindingsByIds(currentObservations.map { it.findingId }.distinct())
            .associateBy { it.id }
        val scans = runs.map { run ->
            val previousRun = previous[run.validationStamp.id()]
            BuildFindingsComputation.Scan(
                validationStampId = run.validationStamp.id(),
                validationStampName = run.validationStamp.name,
                kind = kinds[run.id()],
                observations = observations[run.id()] ?: emptyList(),
                previouslyReported = previousRun?.let {
                    (observations[it.validationRunId] ?: emptyList()).map { observation -> observation.findingId }.toSet()
                },
                previousBuildId = previousRun?.buildId,
            )
        }
        return BuildFindingsScans(
            build = build,
            runs = runs,
            rows = BuildFindingsComputation.consolidate(scans, findings),
            previousBuildId = BuildFindingsComputation.previousBuildId(scans),
            hasPreviousScans = previous.isNotEmpty(),
        )
    }

    override fun getBuildFindingsSummary(build: Build): BuildFindingsSummary? =
        getBuildFindingsScans(build)?.let { getBuildFindingsSummary(it) }

    override fun getBuildFindingsSummary(scans: BuildFindingsScans): BuildFindingsSummary {
        val rows = scans.rows
        val counts = rows.groupingBy { it.highest.severity }.eachCount()
        return BuildFindingsSummary(
            count = rows.size,
            bySeverity = FindingSeverity.entries.associateWith { counts[it] ?: 0 },
            newCount = rows.count { it.new },
            previousBuild = scans.previousBuildId?.let { structureService.getBuild(ID.of(it)) },
            hasPreviousScans = scans.hasPreviousScans,
            scans = scans.runs,
        )
    }

    override fun getBuildFindings(
        build: Build,
        filter: BuildFindingFilter,
        offset: Int,
        size: Int,
        date: LocalDate,
    ): PaginatedList<BuildFinding> {
        // Rejecting a filter which cannot match before anything is read
        FindingComponentCriterion.of(filter.component, filter.noComponent)
        return getBuildFindingsScans(build)?.let { getBuildFindings(it, filter, offset, size, date) }
            ?: PaginatedList.empty()
    }

    override fun getBuildFindings(
        scans: BuildFindingsScans,
        filter: BuildFindingFilter,
        offset: Int,
        size: Int,
        date: LocalDate,
    ): PaginatedList<BuildFinding> {
        val componentCriterion = FindingComponentCriterion.of(filter.component, filter.noComponent)
        val stampRunIds = filter.validationStamp?.takeIf { it.isNotBlank() }?.let { stampName ->
            scans.runs.filter { it.validationStamp.name == stampName }.map { it.id() }.toSet()
        }
        val rows = scans.rows.filter { row ->
            (filter.severity == null || row.highest.severity == filter.severity) &&
                    (filter.kind == null || filter.kind in row.kinds) &&
                    (filter.scanner.isNullOrBlank() || row.finding.scanner == filter.scanner) &&
                    (stampRunIds == null || row.observations.any { it.validationRunId in stampRunIds }) &&
                    (filter.newOnly != true || row.new) &&
                    // The components of the scans of the build only
                    (componentCriterion == null || componentCriterion.matches(row.observations.mapNotNull { it.component }))
        }
        val runs = scans.runs.associateBy { it.id() }
        return page(rows, offset, size).let { page ->
            // State on the branch of the build, whether it counts for the project or not
            val branchId = scans.build.branch.id()
            val exposures = findingRepository.findExposuresByFindings(page.pageItems.map { it.finding.id })
                .filter { it.branchId == branchId }
                .groupBy { it.findingId }
            page.map { row ->
                BuildFinding(
                    finding = row.finding,
                    severity = row.highest.severity,
                    rawSeverity = row.highest.rawSeverity,
                    installedVersion = row.highest.installedVersion,
                    fixedVersion = row.highest.fixedVersion,
                    acceptance = row.highest.acceptance,
                    stateOnBranch = exposures[row.finding.id]?.let { findingExposures ->
                        FindingState.of(FindingExposureState.of(findingExposures.map { it.stateOn(date) }))
                    },
                    new = row.new,
                    observations = row.observations.map { observation ->
                        FindingObservationView(
                            observation = observation,
                            finding = row.finding,
                            validationRun = runs.getValue(observation.validationRunId),
                        )
                    },
                )
            }
        }
    }

    override fun getFindingState(finding: Finding, date: LocalDate): FindingState? =
        if (canSeeFindings(finding.projectId)) {
            findingStateService.getFindingState(finding, date)
        } else {
            null
        }

    override fun getFindingStates(findings: Collection<Finding>, date: LocalDate): Map<Int, FindingState> =
        findings.groupBy { it.projectId }.flatMap { (projectId, projectFindings) ->
            visibleProject(projectId)
                ?.let { project -> findingStateService.getFindingStates(project, projectFindings, date).toList() }
                ?: emptyList()
        }.toMap()

    override fun getFindingExposures(finding: Finding): List<FindingExposureView> =
        getFindingsExposures(listOf(finding))[finding.id] ?: emptyList()

    override fun getFindingsExposures(findings: Collection<Finding>): Map<Int, List<FindingExposureView>> {
        val branches = mutableMapOf<Int, Branch>()
        val stamps = mutableMapOf<Int, ValidationStamp>()
        return findings.groupBy { it.projectId }.flatMap { (projectId, projectFindings) ->
            val project = visibleProject(projectId) ?: return@flatMap emptyList()
            val disabledBranches = findingStateService.getDisabledBranchIds(project)
            val exposures = findingRepository.findExposuresByFindings(projectFindings.map { it.id })
                .filter { it.branchId !in disabledBranches }
            if (exposures.isEmpty()) return@flatMap emptyList()
            val countingBranches = findingStateService.getCountingBranchIds(project)
            val latestComponents = findingRepository.findLatestComponentsByFindings(exposures.map { it.findingId }.distinct())
                .associate { Triple(it.findingId, it.branchId, it.validationStampId) to it.component }
            exposures.groupBy { it.findingId }.map { (findingId, findingExposures) ->
                findingId to findingExposures
                    .map { exposure ->
                        FindingExposureView(
                            exposure = exposure,
                            branch = branches.getOrPut(exposure.branchId) {
                                structureService.getBranch(ID.of(exposure.branchId))
                            },
                            validationStamp = stamps.getOrPut(exposure.validationStampId) {
                                structureService.getValidationStamp(ID.of(exposure.validationStampId))
                            },
                            counts = exposure.branchId in countingBranches,
                            latestComponent = latestComponents[
                                Triple(exposure.findingId, exposure.branchId, exposure.validationStampId)
                            ],
                        )
                    }
                    .sortedWith(
                        compareBy<FindingExposureView> { it.branch.name }
                            .thenBy { it.validationStamp.name }
                    )
            }
        }.toMap()
    }

    override fun getFindingObservations(
        finding: Finding,
        offset: Int,
        size: Int,
        filter: FindingObservationFilter,
    ): PaginatedList<FindingObservationView> {
        if (!canSeeFindings(finding.projectId)) return PaginatedList.empty()
        val disabledBranches = disabledBranchIds(finding)
        val observations = findingRepository.findObservationSightingsByFinding(finding.id)
            .filter { sighting ->
                val time = sighting.observation.time
                // Asking for a disabled branch by its ID still gets its observations
                (if (filter.branchId == null) sighting.branchId !in disabledBranches else sighting.branchId == filter.branchId) &&
                        (filter.validationStampId == null || sighting.validationStampId == filter.validationStampId) &&
                        (filter.from == null || time >= filter.from) &&
                        (filter.to == null || time <= filter.to)
            }
            .map { it.observation }
        return page(observations, offset, size)
            .map { observation ->
                FindingObservationView(
                    observation = observation,
                    finding = finding,
                    validationRun = structureService.getValidationRun(ID.of(observation.validationRunId)),
                )
            }
    }

    override fun getExposurePeriods(exposure: FindingExposureView, date: LocalDate): List<FindingExposurePeriodView> {
        val findingId = exposure.exposure.findingId
        val finding = findingRepository.findFindingById(findingId) ?: return emptyList()
        if (!canSeeFindings(finding.projectId)) return emptyList()
        val periods = findingRepository.findExposurePeriodsByFinding(findingId)
            .filter { it.branchId == exposure.branch.id() && it.validationStampId == exposure.validationStamp.id() }
        if (periods.isEmpty()) return emptyList()
        val sightings = findingRepository.findObservationSightingsByFinding(findingId)
        val now = Time.now
        val runs = RunCache()
        return periods.mapIndexed { index, period ->
            val startedBy = runs[period.startedByValidationRunId]
            val endedBy = runs[period.endedByValidationRunId]
            val nextPeriod = periods.getOrNull(index + 1)
            FindingExposurePeriodView(
                period = period,
                startedBy = startedBy,
                startedInBuild = buildName(startedBy, period.startedInBuild),
                endedBy = endedBy,
                endedInBuild = buildName(endedBy, period.endedInBuild),
                durationSeconds = Duration.between(period.startedAt, period.endedAt ?: now).seconds.coerceAtLeast(0),
                acceptedSpans = FindingHistoryComputation.acceptedSpans(period, sightings, date).map { span ->
                    val run = runs[span.fromValidationRunId]
                    FindingAcceptedSpanView(
                        span = span,
                        fromValidationRun = run,
                        fromBuild = buildName(run, null),
                    )
                },
                branch = exposure.branch,
                nextPeriod = nextPeriod,
                nextStartedBy = runs[nextPeriod?.startedByValidationRunId],
            )
        }
    }

    override fun getFindingFirstSeenIn(finding: Finding): FindingSighting? {
        if (!canSeeFindings(finding.projectId)) return null
        val disabledBranches = disabledBranchIds(finding)
        val period = findingRepository.findExposurePeriodsByFinding(finding.id)
            .filter { it.branchId !in disabledBranches }
            .minWithOrNull(FindingHistoryComputation.periodOrder)
            ?: return null
        val run = RunCache()[period.startedByValidationRunId]
        return FindingSighting(
            time = period.startedAt,
            branch = structureService.getBranch(ID.of(period.branchId)),
            validationStamp = structureService.getValidationStamp(ID.of(period.validationStampId)),
            validationRun = run,
            build = buildName(run, period.startedInBuild),
        )
    }

    override fun getFindingResolvedIn(finding: Finding, date: LocalDate): FindingSighting? {
        if (!canSeeFindings(finding.projectId)) return null
        if (findingStateService.getFindingState(finding, date) != FindingState.RESOLVED) return null
        val countingBranches = findingStateService.getCountingBranchIds(
            structureService.getProject(ID.of(finding.projectId))
        )
        val period = findingRepository.findExposurePeriodsByFinding(finding.id)
            .filter { it.branchId in countingBranches && it.endedAt != null }
            .maxWithOrNull(compareBy<FindingExposurePeriod> { it.endedAt }.thenBy { it.id })
            ?: return null
        val run = RunCache()[period.endedByValidationRunId]
        return FindingSighting(
            time = period.endedAt!!,
            branch = structureService.getBranch(ID.of(period.branchId)),
            validationStamp = structureService.getValidationStamp(ID.of(period.validationStampId)),
            validationRun = run,
            build = buildName(run, period.endedInBuild),
        )
    }

    override fun getFindingHistory(
        finding: Finding,
        offset: Int,
        size: Int,
        date: LocalDate,
    ): PaginatedList<FindingHistoryEntryView> {
        if (!canSeeFindings(finding.projectId)) return PaginatedList.empty()
        val disabledBranches = disabledBranchIds(finding)
        val sightings = findingRepository.findObservationSightingsByFinding(finding.id)
            .filter { it.branchId !in disabledBranches }
        val history = FindingHistoryComputation.history(
            periods = findingRepository.findExposurePeriodsByFinding(finding.id)
                .filter { it.branchId !in disabledBranches },
            sightings = sightings,
            today = date,
        )
        // Component of the scan of each run having observed the finding
        val observedComponents = sightings.associate { it.observation.validationRunId to it.observation.component }
        val branches = mutableMapOf<Int, Branch>()
        val stamps = mutableMapOf<Int, ValidationStamp>()
        val runs = RunCache()
        return page(history, offset, size).map { entry ->
            val run = runs[entry.validationRunId]
            val firstRun = runs[entry.firstValidationRunId]
            val lastRun = runs[entry.lastValidationRunId]
            FindingHistoryEntryView(
                entry = entry,
                branch = branches.getOrPut(entry.branchId) { structureService.getBranch(ID.of(entry.branchId)) },
                validationStamp = stamps.getOrPut(entry.validationStampId) {
                    structureService.getValidationStamp(ID.of(entry.validationStampId))
                },
                validationRun = run,
                build = buildName(run, entry.build),
                firstValidationRun = firstRun,
                firstBuild = buildName(firstRun, null),
                lastValidationRun = lastRun,
                lastBuild = buildName(lastRun, null),
                component = historyComponent(entry.lastValidationRunId ?: entry.validationRunId, observedComponents, runs),
            )
        }
    }

    /**
     * Component of the scan of a run: the one of its observation of the finding, else — for a run
     * which did not report it, like the one of a resolution — the one its findings data records.
     */
    private fun historyComponent(
        validationRunId: Int?,
        observedComponents: Map<Int, String?>,
        runs: RunCache,
    ): String? {
        if (validationRunId == null) return null
        if (validationRunId in observedComponents) return observedComponents[validationRunId]
        return (runs[validationRunId]?.data?.data as? FindingsValidationDataTypeData)?.component
    }

    /**
     * Display name of the build of a run while it exists, else the one which was kept
     */
    private fun buildName(run: ValidationRun?, kept: String?): String? =
        run?.build?.let { build -> buildDisplayNameService.getFirstBuildDisplayName(build) ?: build.name } ?: kept

    /**
     * Runs by ID, each loaded once. A run referenced by a period or an observation exists: a
     * purged one is no longer referenced.
     */
    private inner class RunCache {
        private val runs = mutableMapOf<Int, ValidationRun>()

        operator fun get(id: Int?): ValidationRun? =
            id?.let { runs.getOrPut(it) { structureService.getValidationRun(ID.of(it)) } }
    }

    override fun getFindingAcceptance(finding: Finding): FindingAcceptance? =
        if (canSeeFindings(finding.projectId)) {
            val disabledBranches = disabledBranchIds(finding)
            findingRepository.findObservationSightingsByFinding(finding.id)
                .firstOrNull { it.branchId !in disabledBranches }
                ?.observation?.acceptance
        } else {
            null
        }

    override fun getFindingsLatestObservations(findings: Collection<Finding>): Map<Int, FindingObservation> =
        findings.groupBy { it.projectId }.flatMap { (projectId, projectFindings) ->
            val project = visibleProject(projectId) ?: return@flatMap emptyList()
            findingRepository.findLatestObservationsByFindings(
                findingIds = projectFindings.map { it.id },
                excludedBranchIds = findingStateService.getDisabledBranchIds(project),
            ).entries.map { it.toPair() }
        }.toMap()

    private fun disabledBranchIds(finding: Finding): Set<Int> =
        findingStateService.getDisabledBranchIds(structureService.getProject(ID.of(finding.projectId)))

    /**
     * The findings of a project can be seen by a user who can see the project and who is granted
     * [ProjectFindingsView] on it. The latter alone does not grant the project.
     */
    private fun canSeeFindings(projectId: Int): Boolean = visibleProject(projectId) != null

    private fun visibleProject(projectId: Int): Project? =
        structureService.findProjectByID(ID.of(projectId))?.takeIf {
            securityService.isProjectFunctionGranted(projectId, ProjectFindingsView::class.java)
        }

    private fun <T> page(items: List<T>, offset: Int, size: Int): PaginatedList<T> =
        if (offset >= items.size) {
            PaginatedList.create(emptyList(), offset, size, items.size)
        } else {
            PaginatedList.create(items, offset, size)
        }

    companion object {

        /**
         * The most exposed branches first: by number of critical findings, then of high ones,
         * and so on, then by name.
         */
        private val branchSummaryOrder: Comparator<FindingsBranchSummary> =
            Comparator<FindingsBranchSummary> { a, b ->
                FindingSeverity.entries
                    .map { severity -> (b.open[severity] ?: 0).compareTo(a.open[severity] ?: 0) }
                    .firstOrNull { it != 0 }
                    ?: 0
            }.thenBy { it.branch.name }
    }
}
