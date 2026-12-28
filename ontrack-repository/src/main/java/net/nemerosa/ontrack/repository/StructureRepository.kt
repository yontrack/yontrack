package net.nemerosa.ontrack.repository

import net.nemerosa.ontrack.common.Document
import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.BuildSortDirection
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.structure.PromotionLevel
import net.nemerosa.ontrack.model.structure.PromotionRun
import net.nemerosa.ontrack.model.structure.Reordering
import net.nemerosa.ontrack.model.structure.ValidationRun
import net.nemerosa.ontrack.model.structure.ValidationRunSortingMode
import net.nemerosa.ontrack.model.structure.ValidationRunStatus
import net.nemerosa.ontrack.model.structure.ValidationRunStatusID
import net.nemerosa.ontrack.model.structure.ValidationStamp
import java.time.LocalDateTime
import java.util.Optional
import java.util.function.Consumer
import java.util.function.Function
import java.util.function.Predicate

/**
 * Access to the project entities, all types together.
 *
 * Being replaced, one entity type at a time, by the entity repositories ([ProjectRepository],
 * [BranchRepository], [PromotionLevelRepository], [PromotionRunRepository],
 * [ValidationStampRepository], [ValidationRunRepository]...). The move is a refactoring of
 * `StructureServiceImpl` of its own, carried over to V7.
 *
 * @deprecated Removed in V7. Use the entity repositories instead. See #1928
 */
@Deprecated("Removed in V7. Use the entity repositories instead. See #1928")
interface StructureRepository {

    // Projects

    fun newProject(project: Project): Project

    val projectList: List<Project>

    /**
     * Looks for a project using its ID.
     *
     * @param projectId ID of the project
     * @return Project or `null` if not found
     */
    fun findProjectByID(projectId: ID): Project?

    /**
     * Finds a list of projects using part of their name
     *
     * @param pattern Part to look for, case-insensitive
     * @return List of projects
     */
    fun findProjectsByNamePattern(pattern: String): List<Project>

    /**
     * Finds the projects matching a name pattern and carrying all the given labels, in one query.
     *
     * Both criteria are combined with AND, and so are the labels between themselves: a project
     * is returned only when it carries every one of them. Omitting a criterion (a blank pattern, an
     * empty list of labels) drops it, so that no criterion at all returns the whole list.
     *
     * @param namePattern Part of the name to look for, case-insensitive, or `null`
     * @param labels      Labels the project must all carry, as `category:name` display
     *                    strings (just `name` for a label without a category)
     * @return List of projects, ordered by name
     */
    fun findProjects(namePattern: String?, labels: List<String>): List<Project>

    fun getProject(projectId: ID): Project

    fun getProjectByName(project: String): Optional<Project>

    fun saveProject(project: Project)

    fun deleteProject(projectId: ID): Ack

    // Branches

    /**
     * Looks for a branch using its ID.
     *
     * @param branchId ID of the project
     * @return Branch or `null` if not found
     */
    fun findBranchByID(branchId: ID): Branch?

    fun getBranch(branchId: ID): Branch

    fun getBranchByName(project: String, branch: String): Optional<Branch>

    fun getBranchesForProject(projectId: ID): List<Branch>

    fun newBranch(branch: Branch): Branch

    fun saveBranch(branch: Branch)

    fun deleteBranch(branchId: ID): Ack

    // Builds

    fun newBuild(build: Build): Build

    fun saveBuild(build: Build): Build

    /**
     * Looks for a build using its ID.
     *
     * @param buildId ID of the build
     * @return Build or `null` if not found
     */
    fun findBuildByID(buildId: ID): Build?

    fun getBuild(buildId: ID): Build

    fun getBuildByName(project: String, branch: String, build: String): Optional<Build>

    fun findBuildAfterUsingNumericForm(branchId: ID, buildName: String): Optional<Build>

    fun getBuildCount(branch: Branch): Int

    /**
     * Gets the number of builds of the branch of a build which are more recent than this build.
     *
     * @param build Build to count from
     * @return Number of builds after this one on its own branch, 0 when it is the branch's latest
     */
    fun getNewerBuildCount(build: Build): Int

    /**
     * Gets the number of builds for a project.
     *
     * @param project Project to get the build count for
     * @return Number of builds in this project
     */
    fun getBuildCountForProject(project: Project): Int

    fun getPreviousBuild(build: Build): Build?

    fun getNextBuild(build: Build): Build?

    /**
     * Iterates over the builds of the branch, from the newest to the oldest, until
     * the `buildPredicate` returns `false`.
     */
    fun builds(branch: Branch, buildPredicate: Predicate<Build>) {
        builds(branch, buildPredicate, BuildSortDirection.FROM_NEWEST)
    }

    /**
     * Iterates over the builds of the branch.
     */
    fun builds(branch: Branch, buildPredicate: Predicate<Build>, sortDirection: BuildSortDirection)

    /**
     * Iterates over the builds of the project, from the newest to the oldest, until
     * the `buildPredicate` returns `false`.
     */
    fun builds(project: Project, buildPredicate: Predicate<Build>)

    fun getLastBuildForBranch(branch: Branch): Build?

    fun deleteBuild(buildId: ID): Ack

    // Promotion levels

    fun getPromotionLevelListForBranch(branchId: ID): List<PromotionLevel>

    fun newPromotionLevel(promotionLevel: PromotionLevel): PromotionLevel

    fun getPromotionLevel(promotionLevelId: ID): PromotionLevel

    /**
     * Looks for a promotion level using its ID.
     *
     * @param promotionLevelId ID of the promotion level
     * @return Promotion level or `null` if not found
     */
    fun findPromotionLevelByID(promotionLevelId: ID): PromotionLevel?

    fun getPromotionLevelByName(project: String, branch: String, promotionLevel: String): Optional<PromotionLevel>

    fun getPromotionLevelByName(branch: Branch, promotionLevel: String): Optional<PromotionLevel>

    fun getPromotionLevelImage(promotionLevelId: ID): Document

    fun setPromotionLevelImage(promotionLevelId: ID, document: Document?)

    fun savePromotionLevel(promotionLevel: PromotionLevel)

    fun deletePromotionLevel(promotionLevelId: ID): Ack

    fun reorderPromotionLevels(branchId: ID, reordering: Reordering)

    // Promotion runs

    fun newPromotionRun(promotionRun: PromotionRun): PromotionRun

    fun getPromotionRun(promotionRunId: ID): PromotionRun

    /**
     * Looks for a promotion run using its ID.
     *
     * @param promotionRunId ID of the promotion run
     * @return Promotion run or `null` if not found
     */
    fun findPromotionRunByID(promotionRunId: ID): PromotionRun?

    fun deletePromotionRun(promotionRunId: ID): Ack

    fun getPromotionRunsForBuild(build: Build): List<PromotionRun>

    fun getLastPromotionRunsForBuild(build: Build): List<PromotionRun>

    /**
     * Optimized version of [getLastPromotionRunsForBuild] with cached list of
     * promotion levels
     */
    fun getLastPromotionRunsForBuild(build: Build, promotionLevels: List<PromotionLevel>): List<PromotionRun>

    fun getLastPromotionRunForPromotionLevel(promotionLevel: PromotionLevel): PromotionRun?

    fun getLastPromotionRun(build: Build, promotionLevel: PromotionLevel): Optional<PromotionRun>

    fun getPromotionRunsForBuildAndPromotionLevel(build: Build, promotionLevel: PromotionLevel): List<PromotionRun>

    fun getPromotionRunsForPromotionLevel(promotionLevel: PromotionLevel): List<PromotionRun>

    fun getEarliestPromotionRunAfterBuild(promotionLevel: PromotionLevel, build: Build): Optional<PromotionRun>

    /**
     * Updates all promotion levels having the same name than the model, on all branches. The description
     * and the image are copied from the model.
     *
     * @param promotionLevelId ID of the model
     */
    fun bulkUpdatePromotionLevels(promotionLevelId: ID)

    // Validation stamps

    fun getValidationStampListForBranch(branchId: ID): List<ValidationStamp>

    fun newValidationStamp(validationStamp: ValidationStamp): ValidationStamp

    fun getValidationStamp(validationStampId: ID): ValidationStamp

    /**
     * Looks for a validation stamp using its ID.
     *
     * @param validationStampId ID of the validation stamp
     * @return Validation stamp or `null` if not found
     */
    fun findValidationStampByID(validationStampId: ID): ValidationStamp?

    fun getValidationStampByName(project: String, branch: String, validationStamp: String): Optional<ValidationStamp>

    fun getValidationStampByName(branch: Branch, validationStamp: String): Optional<ValidationStamp>

    fun getValidationStampImage(validationStampId: ID): Document

    fun setValidationStampImage(validationStampId: ID, document: Document?)

    fun bulkUpdateValidationStamps(validationStampId: ID)

    fun saveValidationStamp(validationStamp: ValidationStamp)

    fun deleteValidationStamp(validationStampId: ID): Ack

    fun deleteValidationRun(validationRunId: ID): Ack

    fun reorderValidationStamps(branchId: ID, reordering: Reordering)

    // Validation runs

    /**
     * Looping over ALL validation runs.
     *
     * @param validationRunStatusService Run status mapping function (provided by caller)
     * @param processing                 Processing code
     */
    fun forEachValidationRun(
        validationRunStatusService: Function<String, ValidationRunStatusID>,
        processing: Consumer<ValidationRun>,
    )

    fun newValidationRun(
        validationRun: ValidationRun,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): ValidationRun

    fun getValidationRun(
        validationRunId: ID,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): ValidationRun

    /**
     * Looks for a validation run using its ID.
     *
     * @param validationRunId ID of the validation run
     * @return Validation run or `null` if not found
     */
    fun findValidationRunByID(
        validationRunId: ID,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): ValidationRun?

    /**
     * Gets the list of validation runs for a build.
     *
     * @param build                      Build to get the validation runs for
     * @param offset                     Offset in the list
     * @param count                      Maximum number of elements to return
     * @param validationRunStatusService Run status mapping function (provided by caller)
     * @param sortingMode                How to sort the runs (null is [ValidationRunSortingMode.ID] by default)
     * @param validationStampIds         IDs of the validation stamps to restrict the runs to (null for all, must not be empty)
     * @return List of validation runs
     */
    fun getValidationRunsForBuild(
        build: Build,
        offset: Int,
        count: Int,
        sortingMode: ValidationRunSortingMode?,
        statuses: List<String>?,
        validationStampIds: List<Int>?,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): List<ValidationRun>

    /**
     * Gets the number of validation runs for a build.
     *
     * @param build Build to get the validation runs for
     * @param validationStampIds IDs of the validation stamps to restrict the runs to (null for all, must not be empty)
     * @return Number of validation runs
     */
    fun getValidationRunsCountForBuild(
        build: Build,
        statuses: List<String>?,
        validationStampIds: List<Int>? = null,
    ): Int

    fun getValidationRunsForBuildAndValidationStamp(
        build: Build,
        validationStamp: ValidationStamp,
        offset: Int,
        count: Int,
        sortingMode: ValidationRunSortingMode?,
        statuses: List<String>?,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): List<ValidationRun>

    fun getValidationRunsForBuildAndValidationStampAndStatus(
        build: Build,
        validationStamp: ValidationStamp,
        statuses: List<ValidationRunStatusID>,
        offset: Int,
        count: Int,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): List<ValidationRun>

    fun getValidationRunsForValidationStamp(
        validationStamp: ValidationStamp,
        offset: Int,
        count: Int,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): List<ValidationRun>

    /**
     * Gets the list of validation runs for a validation stamp between two timestamps.
     */
    fun getValidationRunsForValidationStampBetweenDates(
        validationStamp: ValidationStamp,
        start: LocalDateTime,
        end: LocalDateTime,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): List<ValidationRun>

    fun getValidationRunsForValidationStampAndStatus(
        validationStamp: ValidationStamp,
        statuses: List<ValidationRunStatusID>,
        offset: Int,
        count: Int,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): List<ValidationRun>

    fun getValidationRunsForStatus(
        branch: Branch,
        statuses: List<ValidationRunStatusID>,
        offset: Int,
        count: Int,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): List<ValidationRun>

    /**
     * Gets the total number of validation runs for a build and a validation stamp
     *
     * @param buildId           ID of the build
     * @param validationStampId ID of the validation stamp
     * @return Number of validation runs for the validation stamp
     */
    fun getValidationRunsCountForBuildAndValidationStamp(
        buildId: ID,
        validationStampId: ID,
        statuses: List<String>?,
    ): Int

    /**
     * Gets the validation runs of a build for several validation stamps at once, in a constant
     * number of queries whatever the number of validation stamps (#2285).
     *
     * For each validation stamp, the runs are the same as the ones returned by
     * [getValidationRunsForBuildAndValidationStamp] with the default sorting (most recent first)
     * and no status filter.
     *
     * @param build Build to get the runs of
     * @param validationStamps Validation stamps to get the runs for
     * @param offset Offset in the list of runs of each validation stamp
     * @param count Maximum number of runs to return for each validation stamp
     * @param validationRunStatusService Converts a status ID into its definition
     * @return Index of validation stamp ID to its runs, most recent first. Validation stamps
     * without any run in the requested range are not indexed.
     */
    fun getValidationRunsForBuildPerValidationStamp(
        build: Build,
        validationStamps: List<ValidationStamp>,
        offset: Int,
        count: Int,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): Map<Int, List<ValidationRun>>

    /**
     * Counts the validation runs of a build, per validation stamp and per last status of the runs,
     * in one query for all the validation stamps of the build.
     *
     * @param buildId ID of the build
     * @return Index of validation stamp ID to the counts of runs per ID of their last status.
     * Validation stamps without any run for the build are not indexed.
     */
    fun getValidationRunStatusCountsForBuild(buildId: ID): Map<Int, Map<String, Int>>

    /**
     * Gets the total number of validation runs for a validation stamp
     *
     * @param validationStampId ID of the validation stamp
     * @return Number of validation runs for the validation stamp
     */
    fun getValidationRunsCountForValidationStamp(validationStampId: ID): Int

    /**
     * Gets the number of validation runs for a validation stamp whose **last** status is one of
     * the given statuses.
     *
     * @param validationStampId ID of the validation stamp
     * @param statuses          Accepted statuses for the last status of the runs
     * @return Number of matching validation runs
     */
    fun getValidationRunsCountForValidationStampAndStatus(
        validationStampId: ID,
        statuses: List<ValidationRunStatusID>,
    ): Int

    fun newValidationRunStatus(validationRun: ValidationRun, runStatus: ValidationRunStatus): ValidationRun

    /**
     * Gets the parent validation run for a given validation run status ID
     */
    fun getParentValidationRun(
        validationRunStatusId: ID,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): ValidationRun

    /**
     * Loads a validation run status
     */
    fun getValidationRunStatus(
        id: ID,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): ValidationRunStatus?

    /**
     * Saves a comment for a run status
     */
    fun saveValidationRunStatusComment(runStatus: ValidationRunStatus, comment: String)
}
