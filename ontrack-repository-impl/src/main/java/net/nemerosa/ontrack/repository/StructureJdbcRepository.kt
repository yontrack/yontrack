package net.nemerosa.ontrack.repository

import net.nemerosa.ontrack.common.Document
import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.exceptions.BranchNameAlreadyDefinedException
import net.nemerosa.ontrack.model.exceptions.BranchNotFoundException
import net.nemerosa.ontrack.model.exceptions.BuildNameAlreadyDefinedException
import net.nemerosa.ontrack.model.exceptions.BuildNotFoundException
import net.nemerosa.ontrack.model.exceptions.ProjectNameAlreadyDefinedException
import net.nemerosa.ontrack.model.exceptions.ProjectNotFoundException
import net.nemerosa.ontrack.model.exceptions.PromotionLevelNameAlreadyDefinedException
import net.nemerosa.ontrack.model.exceptions.PromotionLevelNotFoundException
import net.nemerosa.ontrack.model.exceptions.PromotionRunNotFoundException
import net.nemerosa.ontrack.model.exceptions.ValidationRunNotFoundException
import net.nemerosa.ontrack.model.exceptions.ValidationStampNameAlreadyDefinedException
import net.nemerosa.ontrack.model.exceptions.ValidationStampNotFoundException
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.BuildSortDirection
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.NameDescription
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.structure.PromotionLevel
import net.nemerosa.ontrack.model.structure.PromotionRun
import net.nemerosa.ontrack.model.structure.PromotionRunFieldValue
import net.nemerosa.ontrack.model.structure.Reordering
import net.nemerosa.ontrack.model.structure.ValidationDataTypeService
import net.nemerosa.ontrack.model.structure.ValidationRun
import net.nemerosa.ontrack.model.structure.ValidationRunData
import net.nemerosa.ontrack.model.structure.ValidationRunSortingMode
import net.nemerosa.ontrack.model.structure.ValidationRunStatus
import net.nemerosa.ontrack.model.structure.ValidationRunStatusID
import net.nemerosa.ontrack.model.structure.ValidationStamp
import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import org.apache.commons.lang3.StringUtils
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.PreparedStatementCallback
import org.springframework.jdbc.core.RowCallbackHandler
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.LocalDateTime
import java.util.Optional
import java.util.function.Consumer
import java.util.function.Function
import java.util.function.Predicate
import javax.sql.DataSource

@Repository
class StructureJdbcRepository(
    dataSource: DataSource,
    private val validationDataTypeService: ValidationDataTypeService,
    private val validationDataTypeConfigRepository: ValidationDataTypeConfigRepository,
) : AbstractJdbcRepository(dataSource), StructureRepository {

    private val logger: Logger = LoggerFactory.getLogger(javaClass)

    override fun newProject(project: Project): Project {
        // Creation
        try {
            val id = dbCreate(
                "INSERT INTO PROJECTS(NAME, DESCRIPTION, DISABLED, CREATION, CREATOR) VALUES (:name, :description, :disabled, :creation, :creator)",
                params("name", project.name)
                    .addValue("description", project.description)
                    .addValue("disabled", project.isDisabled)
                    .addValue("creation", dateTimeForDB(project.signature.time))
                    .addValue("creator", project.signature.user.name)
            )
            // Returns with ID
            return project.withId(id(id))
        } catch (_: DuplicateKeyException) {
            throw ProjectNameAlreadyDefinedException(project.name)
        }
    }

    override val projectList: List<Project>
        get() = jdbcTemplate.query(
            "SELECT * FROM PROJECTS ORDER BY NAME"
        ) { rs, _ -> toProject(rs) }

    override fun findProjectByID(projectId: ID): Project? =
        getFirstItem(
            "SELECT * FROM PROJECTS WHERE ID = :id",
            params("id", projectId.value)
        ) { rs, _ -> toProject(rs) }

    override fun findProjectsByNamePattern(pattern: String): List<Project> =
        namedParameterJdbcTemplate.query(
            "SELECT * FROM PROJECTS WHERE NAME ILIKE :pattern ORDER BY NAME",
            params("pattern", "%$pattern%")
        ) { rs, _ -> toProject(rs) }

    override fun findProjects(namePattern: String?, labels: List<String>): List<Project> {
        val sql = StringBuilder("SELECT * FROM PROJECTS P WHERE 1 = 1")
        val params = noParams()
        if (StringUtils.isNotBlank(namePattern)) {
            sql.append(" AND P.NAME ILIKE :namePattern")
            params.addValue("namePattern", "%$namePattern%")
        }
        if (labels.isNotEmpty()) {
            // Counting the filtered labels the project carries and requiring them all is what
            // combines the labels with AND, in the same query as the name filter.
            sql.append(" AND (").append(
                "SELECT COUNT(DISTINCT COALESCE(L.CATEGORY || ':' || L.NAME, L.NAME))\n" +
                        "FROM PROJECT_LABEL PL\n" +
                        "INNER JOIN LABEL L ON L.ID = PL.LABEL_ID\n" +
                        "WHERE PL.PROJECT_ID = P.ID\n" +
                        "AND COALESCE(L.CATEGORY || ':' || L.NAME, L.NAME) IN (:labels)\n"
            ).append(") = :labelCount")
            val distinctLabels: Set<String> = LinkedHashSet(labels)
            params.addValue("labels", distinctLabels)
            params.addValue("labelCount", distinctLabels.size)
        }
        sql.append(" ORDER BY P.NAME")
        return namedParameterJdbcTemplate.query(
            sql.toString(),
            params
        ) { rs, _ -> toProject(rs) }
    }

    override fun getProject(projectId: ID): Project =
        findProjectByID(projectId) ?: throw ProjectNotFoundException(projectId)

    override fun getProjectByName(project: String): Optional<Project> =
        Optional.ofNullable(
            getFirstItem(
                "SELECT * FROM PROJECTS WHERE NAME = :name",
                params("name", project)
            ) { rs, _ -> toProject(rs) }
        )

    override fun saveProject(project: Project) {
        try {
            namedParameterJdbcTemplate.update(
                "UPDATE PROJECTS SET NAME = :name, DESCRIPTION = :description, DISABLED = :disabled, CREATION = :creation, CREATOR = :creator  WHERE ID = :id",
                params("name", project.name)
                    .addValue("description", project.description)
                    .addValue("disabled", project.isDisabled)
                    .addValue("creation", dateTimeForDB(project.signature.time))
                    .addValue("creator", project.signature.user.name)
                    .addValue("id", project.id.value)
            )
        } catch (_: DuplicateKeyException) {
            throw ProjectNameAlreadyDefinedException(project.name)
        }
    }

    override fun deleteProject(projectId: ID): Ack =
        Ack.one(
            namedParameterJdbcTemplate.update(
                "DELETE FROM PROJECTS WHERE ID = :id",
                params("id", projectId.value)
            )
        )

    override fun findBranchByID(branchId: ID): Branch? =
        getFirstItem(
            "SELECT * FROM BRANCHES WHERE ID = :id",
            params("id", branchId.value)
        ) { rs, _ -> toBranch(rs, ::getProject) }

    override fun getBranch(branchId: ID): Branch =
        findBranchByID(branchId) ?: throw BranchNotFoundException(branchId)

    override fun getBranchByName(project: String, branch: String): Optional<Branch> =
        getProjectByName(project)
            .map { p ->
                getFirstItem(
                    "SELECT * FROM BRANCHES WHERE PROJECTID = :project AND NAME = :name",
                    params("name", branch).addValue("project", p.id())
                ) { rs, _ -> toBranch(rs) { p } }
            }

    override fun getBranchesForProject(projectId: ID): List<Branch> {
        val project = getProject(projectId)
        return namedParameterJdbcTemplate.query(
            "SELECT * FROM BRANCHES WHERE PROJECTID = :projectId ORDER BY ID DESC",
            params("projectId", projectId.value)
        ) { rs, _ -> toBranch(rs) { project } }
    }

    override fun newBranch(branch: Branch): Branch {
        // Creation
        try {
            val id = dbCreate(
                "INSERT INTO BRANCHES(PROJECTID, NAME, DESCRIPTION, DISABLED, CREATION, CREATOR) VALUES (:projectId, :name, :description, :disabled, :creation, :creator)",
                params("name", branch.name)
                    .addValue("description", branch.description)
                    .addValue("disabled", branch.isDisabled)
                    .addValue("projectId", branch.project.id())
                    .addValue("creation", dateTimeForDB(branch.signature.time))
                    .addValue("creator", branch.signature.user.name)
            )
            // Returns with ID
            return branch.withId(id(id))
        } catch (_: DuplicateKeyException) {
            throw BranchNameAlreadyDefinedException(branch.name)
        }
    }

    override fun saveBranch(branch: Branch) {
        // Update
        try {
            namedParameterJdbcTemplate.update(
                "UPDATE BRANCHES SET NAME = :name, DESCRIPTION = :description, DISABLED = :disabled, CREATION = :creation, CREATOR = :creator WHERE ID = :id",
                params("name", branch.name)
                    .addValue("description", branch.description)
                    .addValue("disabled", branch.isDisabled)
                    .addValue("creation", dateTimeForDB(branch.signature.time))
                    .addValue("creator", branch.signature.user.name)
                    .addValue("id", branch.id())
            )
        } catch (_: DuplicateKeyException) {
            throw BranchNameAlreadyDefinedException(branch.name)
        }
    }

    override fun deleteBranch(branchId: ID): Ack =
        Ack.one(
            namedParameterJdbcTemplate.update(
                "DELETE FROM BRANCHES WHERE ID = :id",
                params("id", branchId.value)
            )
        )

    override fun builds(branch: Branch, buildPredicate: Predicate<Build>, sortDirection: BuildSortDirection) {
        val order = if (sortDirection == BuildSortDirection.FROM_NEWEST) "DESC" else "ASC"
        namedParameterJdbcTemplate.execute(
            "SELECT * FROM BUILDS WHERE BRANCHID = :branchId ORDER BY ID $order",
            params("branchId", branch.id()),
            PreparedStatementCallback<Any?> { ps ->
                val rs = ps.executeQuery()
                var goingOn = true
                while (rs.next() && goingOn) {
                    // Gets the builds
                    val build = toBuild(rs) { branch }
                    // Dealing with this build
                    goingOn = buildPredicate.test(build)
                }
                null
            }
        )
    }

    override fun builds(project: Project, buildPredicate: Predicate<Build>) {
        namedParameterJdbcTemplate.execute(
            "SELECT B.* FROM BUILDS B INNER JOIN BRANCHES R ON R.ID = B.BRANCHID AND R.PROJECTID = :projectId ORDER BY B.ID DESC",
            params("projectId", project.id()),
            PreparedStatementCallback<Any?> { ps ->
                val rs = ps.executeQuery()
                var goingOn = true
                while (rs.next() && goingOn) {
                    // Gets the builds
                    val build = toBuild(rs, ::getBranch)
                    // Dealing with this build
                    goingOn = buildPredicate.test(build)
                }
                null
            }
        )
    }

    override fun getLastBuildForBranch(branch: Branch): Build? =
        getFirstItem(
            "SELECT * FROM BUILDS WHERE BRANCHID = :branch ORDER BY ID DESC LIMIT 1",
            params("branch", branch.id())
        ) { rs, _ -> toBuild(rs) { branch } }

    override fun deleteBuild(buildId: ID): Ack =
        Ack.one(
            namedParameterJdbcTemplate.update(
                "DELETE FROM BUILDS WHERE ID = :id",
                params("id", buildId.value)
            )
        )

    protected fun toBuild(rs: ResultSet, branchSupplier: (ID) -> Branch): Build =
        Build.of(
            branchSupplier(id(rs, "branchId")),
            NameDescription(
                rs.getString("name"),
                rs.getString("description")
            ),
            readSignatureWithActor(rs)
        ).withId(id(rs))

    override fun newBuild(build: Build): Build {
        // Creation
        try {
            val id = dbCreate(
                "INSERT INTO BUILDS(BRANCHID, NAME, DESCRIPTION, CREATION, CREATOR, ACTOR) VALUES (:branchId, :name, :description, :creation, :creator, CAST(:actor AS JSONB))",
                params("name", build.name)
                    .addValue("description", build.description)
                    .addValue("branchId", build.branch.id())
                    .addValue("creation", dateTimeForDB(build.signature.time))
                    .addValue("creator", build.signature.user.name)
                    .addValue("actor", writeSignatureActor(build.signature))
            )
            return build.withId(id(id))
        } catch (_: DuplicateKeyException) {
            throw BuildNameAlreadyDefinedException(build.name)
        }
    }

    override fun saveBuild(build: Build): Build {
        // Update
        try {
            namedParameterJdbcTemplate.update(
                "UPDATE BUILDS SET NAME = :name, DESCRIPTION = :description, CREATION = :creation, CREATOR = :creator, ACTOR = CAST(:actor AS JSONB) WHERE ID = :id",
                params("name", build.name)
                    .addValue("description", build.description)
                    .addValue("creation", dateTimeForDB(build.signature.time))
                    .addValue("creator", build.signature.user.name)
                    .addValue("actor", writeSignatureActor(build.signature))
                    .addValue("id", build.id())
            )
            return build
        } catch (_: DuplicateKeyException) {
            throw BuildNameAlreadyDefinedException(build.name)
        }
    }

    override fun findBuildByID(buildId: ID): Build? =
        getFirstItem(
            "SELECT * FROM BUILDS WHERE ID = :id",
            params("id", buildId.value)
        ) { rs, _ -> toBuild(rs, ::getBranch) }

    override fun getBuild(buildId: ID): Build =
        findBuildByID(buildId) ?: throw BuildNotFoundException(buildId)

    override fun getBuildByName(project: String, branch: String, build: String): Optional<Build> =
        getBranchByName(project, branch).map { b ->
            getFirstItem(
                "SELECT * FROM BUILDS WHERE NAME = :name AND BRANCHID = :branchId",
                params("name", build).addValue("branchId", b.id())
            ) { rs, _ -> toBuild(rs, ::getBranch) }
        }

    override fun findBuildAfterUsingNumericForm(branchId: ID, buildName: String): Optional<Build> =
        Optional.ofNullable(
            getFirstItem(
                "SELECT * FROM (SELECT * FROM BUILDS WHERE BRANCHID = :branch AND NAME ~ '[0-9]+') AS MATCH_BUILDS " +
                        "WHERE CAST(NAME AS INT) >= CAST(:name AS INT) ORDER BY CAST(NAME AS INT) " +
                        "LIMIT 1",
                params("branch", branchId.value).addValue("name", buildName)
            ) { rs, _ -> toBuild(rs, ::getBranch) }
        )

    override fun getBuildCount(branch: Branch): Int =
        namedParameterJdbcTemplate.queryForObject(
            "SELECT COUNT(ID) FROM BUILDS WHERE BRANCHID = :branchId",
            params("branchId", branch.id()),
            Int::class.javaObjectType
        )!!

    override fun getNewerBuildCount(build: Build): Int =
        // Ordered by ID, like getPreviousBuild and getNextBuild just below: on one branch a higher
        // build ID is a later build, and that is the ordering the whole build model rests on
        namedParameterJdbcTemplate.queryForObject(
            "SELECT COUNT(ID) FROM BUILDS WHERE BRANCHID = :branchId AND ID > :buildId",
            params("branchId", build.branch.id()).addValue("buildId", build.id()),
            Int::class.javaObjectType
        )!!

    override fun getBuildCountForProject(project: Project): Int =
        namedParameterJdbcTemplate.queryForObject(
            "SELECT COUNT(B.ID) " +
                    "FROM BUILDS B " +
                    "INNER JOIN BRANCHES BR ON BR.ID = B.BRANCHID " +
                    "WHERE BR.PROJECTID = :projectId",
            params("projectId", project.id()),
            Int::class.javaObjectType
        )!!

    override fun getPreviousBuild(build: Build): Build? =
        getFirstItem(
            "SELECT * FROM BUILDS WHERE BRANCHID = :branch AND ID < :id ORDER BY ID DESC LIMIT 1",
            params("branch", build.branch.id()).addValue("id", build.id())
        ) { rs, _ -> toBuild(rs, ::getBranch) }

    override fun getNextBuild(build: Build): Build? =
        getFirstItem(
            "SELECT * FROM BUILDS WHERE BRANCHID = :branch AND ID > :id ORDER BY ID ASC LIMIT 1",
            params("branch", build.branch.id()).addValue("id", build.id())
        ) { rs, _ -> toBuild(rs, ::getBranch) }

    override fun getPromotionLevelListForBranch(branchId: ID): List<PromotionLevel> {
        val branch = getBranch(branchId)
        return namedParameterJdbcTemplate.query(
            "SELECT * FROM PROMOTION_LEVELS WHERE BRANCHID = :branchId ORDER BY ORDERNB",
            params("branchId", branchId.value)
        ) { rs, _ -> toPromotionLevel(rs) { branch } }
    }

    override fun newPromotionLevel(promotionLevel: PromotionLevel): PromotionLevel {
        // Creation
        try {
            // Order nb = max + 1
            val orderNbValue: Int? = getFirstItem(
                "SELECT MAX(ORDERNB) FROM promotion_levels WHERE BRANCHID = :branchId",
                params("branchId", promotionLevel.branch.id()),
                Int::class.javaObjectType
            )
            val orderNb = if (orderNbValue != null) orderNbValue + 1 else 0
            // Insertion
            val id = dbCreate(
                "INSERT INTO PROMOTION_LEVELS(BRANCHID, NAME, DESCRIPTION, ORDERNB, CREATION, CREATOR) VALUES (:branchId, :name, :description, :orderNb, :creation, :creator)",
                params("name", promotionLevel.name)
                    .addValue("description", promotionLevel.description)
                    .addValue("branchId", promotionLevel.branch.id())
                    .addValue("orderNb", orderNb)
                    .addValue("creation", dateTimeForDB(promotionLevel.signature.time))
                    .addValue("creator", promotionLevel.signature.user.name)
            )
            return promotionLevel.withId(id(id))
        } catch (_: DuplicateKeyException) {
            throw PromotionLevelNameAlreadyDefinedException(promotionLevel.name)
        }
    }

    override fun getPromotionLevel(promotionLevelId: ID): PromotionLevel =
        findPromotionLevelByID(promotionLevelId) ?: throw PromotionLevelNotFoundException(promotionLevelId)

    override fun findPromotionLevelByID(promotionLevelId: ID): PromotionLevel? =
        getFirstItem(
            "SELECT * FROM PROMOTION_LEVELS WHERE ID = :id",
            params("id", promotionLevelId.value)
        ) { rs, _ -> toPromotionLevel(rs, ::getBranch) }

    override fun getPromotionLevelByName(
        project: String,
        branch: String,
        promotionLevel: String,
    ): Optional<PromotionLevel> =
        getBranchByName(project, branch)
            .flatMap { b -> getPromotionLevelByName(b, promotionLevel) }

    override fun getPromotionLevelByName(branch: Branch, promotionLevel: String): Optional<PromotionLevel> =
        getOptional(
            "SELECT * FROM PROMOTION_LEVELS WHERE BRANCHID = :branch AND NAME = :name",
            params("name", promotionLevel).addValue("branch", branch.id())
        ) { rs, _ -> toPromotionLevel(rs) { branch } }

    override fun getPromotionLevelImage(promotionLevelId: ID): Document =
        getOptional(
            "SELECT IMAGETYPE, IMAGEBYTES FROM PROMOTION_LEVELS WHERE ID = :id",
            params("id", promotionLevelId.value)
        ) { rs, _ -> toDocument(rs) }.orElse(Document.EMPTY)

    override fun setPromotionLevelImage(promotionLevelId: ID, document: Document?) {
        namedParameterJdbcTemplate.update(
            "UPDATE PROMOTION_LEVELS SET IMAGETYPE = :type, IMAGEBYTES = :content WHERE ID = :id",
            params("id", promotionLevelId.value)
                .addValue("type", document?.type)
                .addValue("content", document?.content)
        )
    }

    override fun savePromotionLevel(promotionLevel: PromotionLevel) {
        // Update
        try {
            namedParameterJdbcTemplate.update(
                "UPDATE PROMOTION_LEVELS SET NAME = :name, DESCRIPTION = :description WHERE ID = :id",
                params("name", promotionLevel.name)
                    .addValue("description", promotionLevel.description)
                    .addValue("id", promotionLevel.id())
            )
        } catch (_: DuplicateKeyException) {
            throw PromotionLevelNameAlreadyDefinedException(promotionLevel.name)
        }
    }

    override fun deletePromotionLevel(promotionLevelId: ID): Ack =
        Ack.one(
            namedParameterJdbcTemplate.update(
                "DELETE FROM PROMOTION_LEVELS WHERE ID = :id",
                params("id", promotionLevelId.value)
            )
        )

    override fun reorderPromotionLevels(branchId: ID, reordering: Reordering) {
        var order = 1
        for (id in reordering.ids) {
            namedParameterJdbcTemplate.update(
                "UPDATE PROMOTION_LEVELS SET ORDERNB = :order WHERE ID = :id",
                params("id", id).addValue("order", order++)
            )
        }
    }

    override fun newPromotionRun(promotionRun: PromotionRun): PromotionRun =
        promotionRun.withId(
            id(
                dbCreate(
                    "INSERT INTO PROMOTION_RUNS(BUILDID, PROMOTIONLEVELID, CREATION, CREATOR, ACTOR, DESCRIPTION) VALUES (:buildId, :promotionLevelId, :creation, :creator, CAST(:actor AS JSONB), :description)",
                    params("buildId", promotionRun.build.id())
                        .addValue("promotionLevelId", promotionRun.promotionLevel.id())
                        .addValue("description", promotionRun.description)
                        .addValue("creation", dateTimeForDB(promotionRun.signature.time))
                        .addValue("creator", promotionRun.signature.user.name)
                        .addValue("actor", writeSignatureActor(promotionRun.signature))
                )
            )
        )

    override fun getPromotionRun(promotionRunId: ID): PromotionRun =
        findPromotionRunByID(promotionRunId) ?: throw PromotionRunNotFoundException(promotionRunId)

    override fun findPromotionRunByID(promotionRunId: ID): PromotionRun? =
        getFirstItem(
            "SELECT * FROM PROMOTION_RUNS WHERE ID = :id",
            params("id", promotionRunId.value)
        ) { rs, _ -> toPromotionRun(rs, ::getBuild, ::getPromotionLevel) }

    override fun deletePromotionRun(promotionRunId: ID): Ack =
        Ack.one(
            namedParameterJdbcTemplate.update(
                "DELETE FROM PROMOTION_RUNS WHERE ID = :promotionRunId",
                params("promotionRunId", promotionRunId.value)
            )
        )

    override fun getPromotionRunsForBuild(build: Build): List<PromotionRun> =
        namedParameterJdbcTemplate.query(
            "SELECT * FROM PROMOTION_RUNS WHERE BUILDID = :buildId ORDER BY CREATION DESC",
            params("buildId", build.id())
        ) { rs, _ ->
            toPromotionRun(
                rs,
                { build },
                ::getPromotionLevel
            )
        }

    override fun getLastPromotionRunsForBuild(build: Build): List<PromotionRun> {
        // Branch
        val branch = build.branch
        // Promotion levels for the branch
        val promotionLevels = getPromotionLevelListForBranch(branch.id)
        // Gets the last promotion run for each promotion level
        return getLastPromotionRunsForBuild(build, promotionLevels)
    }

    override fun getLastPromotionRunsForBuild(
        build: Build,
        promotionLevels: List<PromotionLevel>,
    ): List<PromotionRun> =
        promotionLevels
            .map { promotionLevel -> getLastPromotionRun(build, promotionLevel) }
            .filter { it.isPresent }
            .map { it.get() }

    override fun getLastPromotionRunForPromotionLevel(promotionLevel: PromotionLevel): PromotionRun? =
        getFirstItem(
            "SELECT PR.* FROM PROMOTION_RUNS PR" +
                    " INNER JOIN BUILDS B ON B.ID = PR.BUILDID" +
                    " WHERE PROMOTIONLEVELID = :promotionLevelId" +
                    " ORDER BY B.ID DESC, PR.ID DESC" +
                    " LIMIT 1",
            params("promotionLevelId", promotionLevel.id())
        ) { rs, _ ->
            toPromotionRun(
                rs,
                ::getBuild,
                { promotionLevel }
            )
        }

    override fun getLastPromotionRun(build: Build, promotionLevel: PromotionLevel): Optional<PromotionRun> =
        Optional.ofNullable(
            getFirstItem(
                "SELECT * FROM PROMOTION_RUNS " +
                        "WHERE BUILDID = :buildId " +
                        "AND PROMOTIONLEVELID = :promotionLevelId " +
                        "ORDER BY CREATION DESC, ID DESC LIMIT 1",
                params("buildId", build.id()).addValue("promotionLevelId", promotionLevel.id())
            ) { rs, _ ->
                toPromotionRun(
                    rs,
                    { build },
                    { promotionLevel }
                )
            }
        )

    override fun getPromotionRunsForBuildAndPromotionLevel(
        build: Build,
        promotionLevel: PromotionLevel,
    ): List<PromotionRun> =
        namedParameterJdbcTemplate.query(
            "SELECT * FROM PROMOTION_RUNS " +
                    "WHERE BUILDID = :buildId " +
                    "AND PROMOTIONLEVELID = :promotionLevelId " +
                    "ORDER BY CREATION DESC, ID DESC",
            params("buildId", build.id()).addValue("promotionLevelId", promotionLevel.id())
        ) { rs, _ ->
            toPromotionRun(
                rs,
                { build },
                { promotionLevel }
            )
        }

    override fun getPromotionRunsForPromotionLevel(promotionLevel: PromotionLevel): List<PromotionRun> =
        namedParameterJdbcTemplate.query(
            "SELECT * FROM PROMOTION_RUNS WHERE PROMOTIONLEVELID = :promotionLevelId ORDER BY CREATION DESC, ID DESC",
            params("promotionLevelId", promotionLevel.id())
        ) { rs, _ ->
            toPromotionRun(
                rs,
                ::getBuild,
                { promotionLevel }
            )
        }

    override fun getEarliestPromotionRunAfterBuild(
        promotionLevel: PromotionLevel,
        build: Build,
    ): Optional<PromotionRun> =
        getOptional(
            "SELECT * FROM PROMOTION_RUNS WHERE PROMOTIONLEVELID = :promotionLevelId AND BUILDID >= :buildId ORDER BY CREATION ASC, ID ASC LIMIT 1",
            params("promotionLevelId", promotionLevel.id())
                .addValue("buildId", build.id())
        ) { rs, _ ->
            toPromotionRun(
                rs,
                ::getBuild,
                { promotionLevel }
            )
        }

    protected fun toPromotionRun(
        rs: ResultSet,
        buildLoader: (ID) -> Build,
        promotionLevelLoader: (ID) -> PromotionLevel,
    ): PromotionRun {
        val runId = id(rs)
        val fieldValues = getPromotionRunFieldValues(runId)
        return PromotionRun.of(
            buildLoader(id(rs, "buildId")),
            promotionLevelLoader(id(rs, "promotionLevelId")),
            readSignatureWithActor(rs),
            rs.getString("description")
        ).withId(runId).withFieldValues(fieldValues)
    }

    private fun getPromotionRunFieldValues(promotionRunId: ID): List<PromotionRunFieldValue> =
        namedParameterJdbcTemplate.query(
            "SELECT field_name, field_value FROM PROMOTION_RUN_FIELD_VALUES WHERE PROMOTION_RUN_ID = :promotionRunId",
            params("promotionRunId", promotionRunId.value)
        ) { rs, _ ->
            PromotionRunFieldValue(
                rs.getString("field_name"),
                readJson(rs.getString("field_value"))
            )
        }

    override fun getValidationStampListForBranch(branchId: ID): List<ValidationStamp> {
        val branch = getBranch(branchId)
        return namedParameterJdbcTemplate.query(
            "SELECT * FROM VALIDATION_STAMPS WHERE BRANCHID = :branchId ORDER BY ORDERNB",
            params("branchId", branchId.value)
        ) { rs, _ -> toValidationStamp(rs) { branch } }
    }

    override fun newValidationStamp(validationStamp: ValidationStamp): ValidationStamp {
        // Creation
        try {
            // Order nb = max + 1
            val orderNbValue: Int? = getFirstItem(
                "SELECT MAX(ORDERNB) FROM VALIDATION_STAMPS WHERE BRANCHID = :branchId",
                params("branchId", validationStamp.branch.id()),
                Int::class.javaObjectType
            )
            val orderNb = if (orderNbValue != null) orderNbValue + 1 else 0
            // Insertion
            val dataType = validationStamp.dataType
            val id = dbCreate(
                "INSERT INTO VALIDATION_STAMPS(BRANCHID, NAME, DESCRIPTION, ORDERNB, CREATION, CREATOR, DATA_TYPE_ID, DATA_TYPE_CONFIG) VALUES (:branchId, :name, :description, :orderNb, :creation, :creator, :dataTypeId, CAST(:dataTypeConfig AS JSONB))",
                params("name", validationStamp.name)
                    .addValue("description", validationStamp.description)
                    .addValue("branchId", validationStamp.branch.id())
                    .addValue("orderNb", orderNb)
                    .addValue("creation", dateTimeForDB(validationStamp.signature.time))
                    .addValue("creator", validationStamp.signature.user.name)
                    .addValue("dataTypeId", dataType?.descriptor?.id)
                    .addValue("dataTypeConfig", if (dataType != null) writeJson(dataType.config) else null)
            )
            return validationStamp.withId(id(id))
        } catch (_: DuplicateKeyException) {
            throw ValidationStampNameAlreadyDefinedException(validationStamp.name)
        }
    }

    override fun getValidationStamp(validationStampId: ID): ValidationStamp =
        findValidationStampByID(validationStampId) ?: throw ValidationStampNotFoundException(validationStampId)

    override fun findValidationStampByID(validationStampId: ID): ValidationStamp? =
        getFirstItem(
            "SELECT * FROM VALIDATION_STAMPS WHERE ID = :id",
            params("id", validationStampId.value)
        ) { rs, _ -> toValidationStamp(rs, ::getBranch) }

    override fun getValidationStampByName(
        project: String,
        branch: String,
        validationStamp: String,
    ): Optional<ValidationStamp> =
        getBranchByName(project, branch)
            .flatMap { b -> getValidationStampByName(b, validationStamp) }

    override fun getValidationStampByName(branch: Branch, validationStamp: String): Optional<ValidationStamp> =
        getOptional(
            "SELECT * FROM VALIDATION_STAMPS WHERE NAME = :name AND BRANCHID = :branch",
            params("name", validationStamp).addValue("branch", branch.id())
        ) { rs, _ -> toValidationStamp(rs) { branch } }

    override fun getValidationStampImage(validationStampId: ID): Document =
        getOptional(
            "SELECT IMAGETYPE, IMAGEBYTES FROM VALIDATION_STAMPS WHERE ID = :id",
            params("id", validationStampId.value)
        ) { rs, _ -> toDocument(rs) }.orElse(Document.EMPTY)

    override fun setValidationStampImage(validationStampId: ID, document: Document?) {
        val validDocument = document?.takeIf { Document.isValid(it) }
        namedParameterJdbcTemplate.update(
            "UPDATE VALIDATION_STAMPS SET IMAGETYPE = :type, IMAGEBYTES = :content WHERE ID = :id",
            params("id", validationStampId.value)
                .addValue("type", validDocument?.type)
                .addValue("content", validDocument?.content)
        )
    }

    override fun bulkUpdatePromotionLevels(promotionLevelId: ID) {
        // Description & name
        val promotionLevel = getPromotionLevel(promotionLevelId)
        val description = promotionLevel.description
        val name = promotionLevel.name
        // Image
        val image = getPromotionLevelImage(promotionLevelId)
        val validImage = image.takeIf { Document.isValid(it) }
        // Bulk update
        namedParameterJdbcTemplate.update(
            "UPDATE PROMOTION_LEVELS SET IMAGETYPE = :type, IMAGEBYTES = :content, DESCRIPTION = :description " +
                    "WHERE ID <> :id AND NAME = :name",
            params("id", promotionLevelId.value)
                .addValue("name", name)
                .addValue("description", description)
                .addValue("type", validImage?.type)
                .addValue("content", validImage?.content)
        )
    }

    override fun bulkUpdateValidationStamps(validationStampId: ID) {
        // Description & name
        val validationStamp = getValidationStamp(validationStampId)
        val description = validationStamp.description
        val name = validationStamp.name
        // Image
        val image = getValidationStampImage(validationStampId)
        val validImage = image.takeIf { Document.isValid(it) }
        // Bulk update
        val dataType = validationStamp.dataType
        namedParameterJdbcTemplate.update(
            "UPDATE VALIDATION_STAMPS SET IMAGETYPE = :type, IMAGEBYTES = :content, DESCRIPTION = :description, " +
                    "DATA_TYPE_ID = :dataTypeId, DATA_TYPE_CONFIG = CAST(:dataTypeConfig AS JSONB) " +
                    "WHERE ID <> :id AND NAME = :name",
            params("id", validationStampId.value)
                .addValue("name", name)
                .addValue("description", description)
                .addValue("type", validImage?.type)
                .addValue("content", validImage?.content)
                .addValue("dataTypeId", dataType?.descriptor?.id)
                .addValue("dataTypeConfig", if (dataType != null) writeJson(dataType.config) else null)
        )
    }

    override fun saveValidationStamp(validationStamp: ValidationStamp) {
        // Update
        try {
            val dataType = validationStamp.dataType
            namedParameterJdbcTemplate.update(
                "UPDATE VALIDATION_STAMPS SET NAME = :name, DESCRIPTION = :description, DATA_TYPE_ID = :dataTypeId, DATA_TYPE_CONFIG = CAST(:dataTypeConfig AS JSONB) WHERE ID = :id",
                params("name", validationStamp.name)
                    .addValue("description", validationStamp.description)
                    .addValue("id", validationStamp.id())
                    .addValue("dataTypeId", dataType?.descriptor?.id)
                    .addValue("dataTypeConfig", if (dataType != null) writeJson(dataType.config) else null)
            )
        } catch (_: DuplicateKeyException) {
            throw ValidationStampNameAlreadyDefinedException(validationStamp.name)
        }
    }

    override fun deleteValidationStamp(validationStampId: ID): Ack =
        Ack.one(
            namedParameterJdbcTemplate.update(
                "DELETE FROM VALIDATION_STAMPS WHERE ID = :id",
                params("id", validationStampId.value)
            )
        )

    override fun deleteValidationRun(validationRunId: ID): Ack =
        Ack.one(
            namedParameterJdbcTemplate.update(
                "DELETE FROM VALIDATION_RUNS WHERE ID = :id",
                params("id", validationRunId.value)
            )
        )

    override fun reorderValidationStamps(branchId: ID, reordering: Reordering) {
        var order = 1
        for (id in reordering.ids) {
            namedParameterJdbcTemplate.update(
                "UPDATE VALIDATION_STAMPS SET ORDERNB = :order WHERE ID = :id",
                params("id", id).addValue("order", order++)
            )
        }
    }

    override fun forEachValidationRun(
        validationRunStatusService: Function<String, ValidationRunStatusID>,
        processing: Consumer<ValidationRun>,
    ) {
        projectList.forEach { project ->
            getBranchesForProject(project.id).forEach { branch ->
                getValidationStampListForBranch(branch.id).forEach { validationStamp ->
                    namedParameterJdbcTemplate.query(
                        "SELECT VR.*, VDR.DATA_TYPE_ID, VDR.DATA " +
                                "FROM VALIDATION_RUNS VR " +
                                "LEFT JOIN VALIDATION_RUN_DATA VDR ON VDR.VALIDATION_RUN = VR.ID " +
                                "WHERE VR.VALIDATIONSTAMPID = :stampId",
                        params("stampId", validationStamp.id()),
                        RowCallbackHandler { rs ->
                            val validationRun = toValidationRun(
                                rs,
                                ::getBuild,
                                { validationStamp },
                                validationRunStatusService
                            )
                            processing.accept(validationRun)
                        }
                    )
                }
            }
        }
    }

    override fun newValidationRun(
        validationRun: ValidationRun,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): ValidationRun {

        // Validation run itself (parent)
        val id = dbCreate(
            "INSERT INTO VALIDATION_RUNS(BUILDID, VALIDATIONSTAMPID) VALUES (:buildId, :validationStampId)",
            params("buildId", validationRun.build.id())
                .addValue("validationStampId", validationRun.validationStamp.id())
        )

        // Data
        val data = validationRun.data
        if (data != null) {
            namedParameterJdbcTemplate.update(
                "INSERT INTO VALIDATION_RUN_DATA(VALIDATION_RUN, DATA_TYPE_ID, DATA) VALUES (:validationRunId, :dataTypeId, CAST(:data AS JSONB))",
                params("validationRunId", id)
                    .addValue("dataTypeId", data.descriptor.id)
                    .addValue("data", writeJson(data.data))
            )
        }

        // Statuses
        validationRun.validationRunStatuses
            .forEach { validationRunStatus -> newValidationRunStatus(id, validationRunStatus) }

        // Reloads the run
        return getValidationRun(ID.of(id), validationRunStatusService)
    }

    override fun getValidationRun(
        validationRunId: ID,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): ValidationRun =
        findValidationRunByID(validationRunId, validationRunStatusService)
            ?: throw ValidationRunNotFoundException(validationRunId)

    override fun findValidationRunByID(
        validationRunId: ID,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): ValidationRun? =
        getFirstItem(
            "SELECT VR.*, VDR.DATA_TYPE_ID, VDR.DATA " +
                    "FROM VALIDATION_RUNS VR " +
                    "LEFT JOIN VALIDATION_RUN_DATA VDR ON VDR.VALIDATION_RUN = VR.ID " +
                    "WHERE VR.ID = :id",
            params("id", validationRunId.value)
        ) { rs, _ ->
            toValidationRun(
                rs,
                ::getBuild,
                ::getValidationStamp,
                validationRunStatusService
            )
        }

    override fun getValidationRunsForBuild(
        build: Build,
        offset: Int,
        count: Int,
        sortingMode: ValidationRunSortingMode?,
        statuses: List<String>?,
        validationStampIds: List<Int>?,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): List<ValidationRun> {
        val actualSortingMode = sortingMode ?: ValidationRunSortingMode.ID
        var sql = "SELECT VR.*, VDR.DATA_TYPE_ID, VDR.DATA " +
                "FROM VALIDATION_RUNS VR " +
                "LEFT JOIN VALIDATION_RUN_DATA VDR ON VDR.VALIDATION_RUN = VR.ID "

        var criterias = ""
        val params = HashMap<String, Any?>()
        params["buildId"] = build.id()
        params["offset"] = offset
        params["limit"] = count

        if (!statuses.isNullOrEmpty()) {
            sql += ValidationRunStatusSql.LAST_STATUS_JOIN
            criterias += "AND VRS.VALIDATIONRUNSTATUSID IN (:statuses) "
            params["statuses"] = statuses
        }

        if (validationStampIds != null) {
            criterias += "AND VR.VALIDATIONSTAMPID IN (:validationStampIds) "
            params["validationStampIds"] = validationStampIds
        }

        val order: String
        when (actualSortingMode) {
            ValidationRunSortingMode.ID -> {
                order = "ORDER BY VR.ID DESC "
            }

            ValidationRunSortingMode.RUN_TIME -> {
                sql += "LEFT JOIN RUN_INFO RI ON RI.VALIDATION_RUN = VR.ID "
                order = "ORDER BY RI.RUN_TIME DESC, VR.ID DESC "
            }

            ValidationRunSortingMode.NAME -> {
                sql += "INNER JOIN VALIDATION_STAMPS VS ON VR.VALIDATIONSTAMPID = VS.ID "
                order = "ORDER BY VS.NAME ASC "
            }
        }

        return namedParameterJdbcTemplate.query(
            sql +
                    "WHERE VR.BUILDID = :buildId " +
                    criterias +
                    order +
                    "LIMIT :limit OFFSET :offset",
            params
        ) { rs, _ ->
            toValidationRun(
                rs,
                { build },
                ::getValidationStamp,
                validationRunStatusService
            )
        }
    }

    override fun getValidationRunsCountForBuild(
        build: Build,
        statuses: List<String>?,
        validationStampIds: List<Int>?,
    ): Int {
        var sql = "SELECT COUNT(VR.ID) FROM VALIDATION_RUNS VR "
        var criterias = "WHERE VR.BUILDID = :buildId "

        val params = HashMap<String, Any?>()
        params["buildId"] = build.id()

        if (!statuses.isNullOrEmpty()) {
            sql += ValidationRunStatusSql.LAST_STATUS_JOIN
            criterias += "AND VRS.VALIDATIONRUNSTATUSID IN (:statuses) "
            params["statuses"] = statuses
        }

        if (validationStampIds != null) {
            criterias += "AND VR.VALIDATIONSTAMPID IN (:validationStampIds) "
            params["validationStampIds"] = validationStampIds
        }

        return namedParameterJdbcTemplate.queryForObject(
            sql + criterias,
            params,
            Int::class.javaObjectType
        )!!
    }

    override fun getValidationRunsForBuildAndValidationStamp(
        build: Build,
        validationStamp: ValidationStamp,
        offset: Int,
        count: Int,
        sortingMode: ValidationRunSortingMode?,
        statuses: List<String>?,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): List<ValidationRun> {

        var sql = "SELECT VR.*, VDR.DATA_TYPE_ID, VDR.DATA " +
                "FROM VALIDATION_RUNS VR " +
                "LEFT JOIN VALIDATION_RUN_DATA VDR ON VDR.VALIDATION_RUN = VR.ID "

        var criterias = "WHERE VR.BUILDID = :buildId " +
                "AND VR.VALIDATIONSTAMPID = :validationStampId "

        val params = HashMap<String, Any?>()
        params["buildId"] = build.id()
        params["validationStampId"] = validationStamp.id()
        params["offset"] = offset
        params["limit"] = count

        if (!statuses.isNullOrEmpty()) {
            sql += ValidationRunStatusSql.LAST_STATUS_JOIN
            criterias += "AND VRS.VALIDATIONRUNSTATUSID IN (:statuses) "
            params["statuses"] = statuses
        }

        val order: String
        val actualSortingMode = sortingMode ?: ValidationRunSortingMode.ID
        when (actualSortingMode) {
            ValidationRunSortingMode.ID -> {
                order = "ORDER BY VR.ID DESC "
            }

            ValidationRunSortingMode.RUN_TIME -> {
                sql += "LEFT JOIN RUN_INFO RI ON RI.VALIDATION_RUN = VR.ID "
                order = "ORDER BY RI.RUN_TIME DESC, VR.ID DESC "
            }

            ValidationRunSortingMode.NAME -> {
                sql += "INNER JOIN VALIDATION_STAMPS VS ON VR.VALIDATIONSTAMPID = VS.ID "
                order = "ORDER BY VS.NAME ASC "
            }
        }

        return namedParameterJdbcTemplate.query(
            sql +
                    criterias +
                    order +
                    "LIMIT :limit OFFSET :offset",
            params
        ) { rs, _ ->
            toValidationRun(
                rs,
                { build },
                { validationStamp },
                validationRunStatusService
            )
        }
    }

    override fun getValidationRunsForBuildAndValidationStampAndStatus(
        build: Build,
        validationStamp: ValidationStamp,
        statuses: List<ValidationRunStatusID>,
        offset: Int,
        count: Int,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): List<ValidationRun> =
        namedParameterJdbcTemplate.query(
            "SELECT VR.*, VDR.DATA_TYPE_ID, VDR.DATA " +
                    "FROM VALIDATION_RUNS VR " +
                    "LEFT JOIN VALIDATION_RUN_DATA VDR ON VDR.VALIDATION_RUN = VR.ID " +
                    ValidationRunStatusSql.LAST_STATUS_JOIN +
                    "WHERE VR.BUILDID = :buildId " +
                    "AND VR.VALIDATIONSTAMPID = :validationStampId " +
                    "AND VRS.VALIDATIONRUNSTATUSID IN (:statuses) " +
                    "ORDER BY VR.ID DESC " +
                    "LIMIT :limit OFFSET :offset",
            params("buildId", build.id()).addValue("validationStampId", validationStamp.id())
                .addValue("statuses", statuses.map { it.id })
                .addValue("limit", count)
                .addValue("offset", offset)
        ) { rs, _ ->
            toValidationRun(
                rs,
                { build },
                { validationStamp },
                validationRunStatusService
            )
        }

    override fun getValidationRunsCountForBuildAndValidationStamp(
        buildId: ID,
        validationStampId: ID,
        statuses: List<String>?,
    ): Int {
        var sql = "SELECT COUNT(VR.ID) FROM VALIDATION_RUNS VR "
        var criterias = "WHERE VR.BUILDID = :buildId AND VR.VALIDATIONSTAMPID = :validationStampId "

        val params = HashMap<String, Any?>()
        params["buildId"] = buildId.get()
        params["validationStampId"] = validationStampId.get()

        if (!statuses.isNullOrEmpty()) {
            sql += ValidationRunStatusSql.LAST_STATUS_JOIN
            criterias += "AND VRS.VALIDATIONRUNSTATUSID IN (:statuses) "
            params["statuses"] = statuses
        }

        return namedParameterJdbcTemplate.queryForObject(
            sql + criterias,
            params,
            Int::class.javaObjectType
        )!!
    }

    override fun getValidationRunsForBuildPerValidationStamp(
        build: Build,
        validationStamps: List<ValidationStamp>,
        offset: Int,
        count: Int,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): Map<Int, List<ValidationRun>> {
        require(offset >= 0) { "The offset must be positive or zero: $offset" }
        if (validationStamps.isEmpty() || count <= 0) {
            return emptyMap()
        }
        val stampsById = validationStamps.associateBy { it.id() }
        // The runs of the requested range of every stamp. RUN_RANK numbers the runs of a stamp from
        // the most recent one, RUN_ORDER from the oldest one - the same as the count of the runs up
        // to this one which [toValidationRun] queries.
        val rangeSql = "SELECT R.* FROM (" +
                "SELECT VR.ID, VR.VALIDATIONSTAMPID, VDR.DATA_TYPE_ID, VDR.DATA, " +
                "ROW_NUMBER() OVER (PARTITION BY VR.VALIDATIONSTAMPID ORDER BY VR.ID DESC) AS RUN_RANK, " +
                "ROW_NUMBER() OVER (PARTITION BY VR.VALIDATIONSTAMPID ORDER BY VR.ID ASC) AS RUN_ORDER " +
                "FROM VALIDATION_RUNS VR " +
                "LEFT JOIN VALIDATION_RUN_DATA VDR ON VDR.VALIDATION_RUN = VR.ID " +
                "WHERE VR.BUILDID = :buildId " +
                "AND VR.VALIDATIONSTAMPID IN (:validationStampIds)" +
                ") R " +
                "WHERE R.RUN_RANK > :offset AND R.RUN_RANK <= :upTo"
        val params = params("buildId", build.id())
            .addValue("validationStampIds", stampsById.keys)
            .addValue("offset", offset.toLong())
            .addValue("upTo", offset.toLong() + count)

        data class RunRow(
            val id: Int,
            val validationStampId: Int,
            val runOrder: Int,
            val data: ValidationRunData<*>?,
        )

        val rows = namedParameterJdbcTemplate.query(
            "$rangeSql ORDER BY R.VALIDATIONSTAMPID, R.RUN_RANK",
            params,
        ) { rs, _ ->
            RunRow(
                id = rs.getInt("ID"),
                validationStampId = rs.getInt("VALIDATIONSTAMPID"),
                runOrder = rs.getInt("RUN_ORDER"),
                data = readValidationRunData(rs),
            )
        }
        if (rows.isEmpty()) {
            return emptyMap()
        }
        // The statuses of all those runs, in one query - joined on the same range rather than
        // listing the IDs of the runs, whose number grows with the number of stamps and the size
        val statuses = LinkedHashMap<Int, MutableList<ValidationRunStatus>>()
        namedParameterJdbcTemplate.query(
            "SELECT VRS.* FROM VALIDATION_RUN_STATUSES VRS " +
                    "INNER JOIN ($rangeSql) RUNS ON RUNS.ID = VRS.VALIDATIONRUNID " +
                    "ORDER BY VRS.VALIDATIONRUNID, VRS.CREATION DESC, VRS.ID DESC",
            params,
            RowCallbackHandler { rs ->
                statuses.computeIfAbsent(rs.getInt("VALIDATIONRUNID")) { mutableListOf() } +=
                    toValidationRunStatus(rs, validationRunStatusService)
            }
        )
        // Building the runs
        val index = LinkedHashMap<Int, MutableList<ValidationRun>>()
        rows.forEach { row ->
            val run = ValidationRun.of(
                build,
                stampsById.getValue(row.validationStampId),
                row.runOrder,
                statuses[row.id] ?: emptyList(),
            )
                .withId(ID.of(row.id))
                .withData(row.data)
            index.computeIfAbsent(row.validationStampId) { mutableListOf() } += run
        }
        return index
    }

    override fun getValidationRunStatusCountsForBuild(buildId: ID): Map<Int, Map<String, Int>> {
        val index = LinkedHashMap<Int, MutableMap<String, Int>>()
        namedParameterJdbcTemplate.query(
            "SELECT VR.VALIDATIONSTAMPID, VRS.VALIDATIONRUNSTATUSID, COUNT(VR.ID) AS RUN_COUNT " +
                    "FROM VALIDATION_RUNS VR " +
                    ValidationRunStatusSql.LAST_STATUS_JOIN +
                    "WHERE VR.BUILDID = :buildId " +
                    "GROUP BY VR.VALIDATIONSTAMPID, VRS.VALIDATIONRUNSTATUSID",
            params("buildId", buildId.get()),
            RowCallbackHandler { rs ->
                index.computeIfAbsent(rs.getInt("VALIDATIONSTAMPID")) { LinkedHashMap() }[rs.getString("VALIDATIONRUNSTATUSID")] =
                    rs.getInt("RUN_COUNT")
            }
        )
        return index
    }

    override fun getValidationRunsForValidationStamp(
        validationStamp: ValidationStamp,
        offset: Int,
        count: Int,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): List<ValidationRun> =
        namedParameterJdbcTemplate.query(
            "SELECT VR.*, VDR.DATA_TYPE_ID, VDR.DATA " +
                    "FROM VALIDATION_RUNS VR " +
                    "LEFT JOIN VALIDATION_RUN_DATA VDR ON VDR.VALIDATION_RUN = VR.ID " +
                    "WHERE VR.VALIDATIONSTAMPID = :validationStampId " +
                    "ORDER BY VR.BUILDID DESC, VR.ID DESC " +
                    "LIMIT :limit OFFSET :offset",
            params("validationStampId", validationStamp.id())
                .addValue("limit", count)
                .addValue("offset", offset)
        ) { rs, _ ->
            toValidationRun(
                rs,
                ::getBuild,
                { validationStamp },
                validationRunStatusService
            )
        }

    override fun getValidationRunsForValidationStampBetweenDates(
        validationStamp: ValidationStamp,
        start: LocalDateTime,
        end: LocalDateTime,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): List<ValidationRun> =
        namedParameterJdbcTemplate.query(
            "SELECT VR.*, VDR.DATA_TYPE_ID, VDR.DATA " +
                    "FROM VALIDATION_RUNS VR " +
                    "LEFT JOIN VALIDATION_RUN_DATA VDR ON VDR.VALIDATION_RUN = VR.ID " +
                    ValidationRunStatusSql.LAST_STATUS_JOIN +
                    "WHERE VR.VALIDATIONSTAMPID = :validationStampId " +
                    "AND VRS.CREATION >= :start AND VRS.CREATION <= :end " +
                    "ORDER BY VR.BUILDID DESC, VR.ID DESC ",
            params("validationStampId", validationStamp.id())
                .addValue("start", Time.store(start))
                .addValue("end", Time.store(end))
        ) { rs, _ ->
            toValidationRun(
                rs,
                ::getBuild,
                { validationStamp },
                validationRunStatusService
            )
        }

    override fun getValidationRunsForValidationStampAndStatus(
        validationStamp: ValidationStamp,
        statuses: List<ValidationRunStatusID>,
        offset: Int,
        count: Int,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): List<ValidationRun> =
        namedParameterJdbcTemplate.query(
            "SELECT VR.*, VDR.DATA_TYPE_ID, VDR.DATA " +
                    "FROM VALIDATION_RUNS VR " +
                    "LEFT JOIN VALIDATION_RUN_DATA VDR ON VDR.VALIDATION_RUN = VR.ID " +
                    ValidationRunStatusSql.LAST_STATUS_JOIN +
                    "WHERE VR.VALIDATIONSTAMPID = :validationStampId " +
                    "AND VRS.VALIDATIONRUNSTATUSID IN (:statuses) " +
                    "ORDER BY VR.BUILDID DESC, VR.ID DESC " +
                    "LIMIT :limit OFFSET :offset",
            params("validationStampId", validationStamp.id())
                .addValue("statuses", statuses.map { it.id })
                .addValue("limit", count)
                .addValue("offset", offset)
        ) { rs, _ ->
            toValidationRun(
                rs,
                ::getBuild,
                { validationStamp },
                validationRunStatusService
            )
        }

    override fun getValidationRunsForStatus(
        branch: Branch,
        statuses: List<ValidationRunStatusID>,
        offset: Int,
        count: Int,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): List<ValidationRun> =
        namedParameterJdbcTemplate.query(
            "SELECT VR.*, VDR.DATA_TYPE_ID, VDR.DATA " +
                    "FROM VALIDATION_RUNS VR " +
                    "LEFT JOIN VALIDATION_RUN_DATA VDR ON VDR.VALIDATION_RUN = VR.ID " +
                    ValidationRunStatusSql.LAST_STATUS_JOIN +
                    "INNER JOIN BUILDS B ON B.ID = VR.BUILDID " +
                    "WHERE B.BRANCHID = :branchId " +
                    "AND VRS.VALIDATIONRUNSTATUSID IN (:statuses) " +
                    "ORDER BY VR.BUILDID DESC, VR.ID DESC " +
                    "LIMIT :limit OFFSET :offset",
            params("branchId", branch.id())
                .addValue("statuses", statuses.map { it.id })
                .addValue("limit", count)
                .addValue("offset", offset)
        ) { rs, _ ->
            toValidationRun(
                rs,
                ::getBuild,
                ::getValidationStamp,
                validationRunStatusService
            )
        }

    override fun getValidationRunsCountForValidationStamp(validationStampId: ID): Int =
        namedParameterJdbcTemplate.queryForObject(
            "SELECT COUNT(ID) FROM VALIDATION_RUNS WHERE VALIDATIONSTAMPID = :validationStampId",
            params("validationStampId", validationStampId.value),
            Int::class.javaObjectType
        )!!

    override fun getValidationRunsCountForValidationStampAndStatus(
        validationStampId: ID,
        statuses: List<ValidationRunStatusID>,
    ): Int {
        if (statuses.isEmpty()) {
            return 0
        }
        return namedParameterJdbcTemplate.queryForObject(
            "SELECT COUNT(VR.ID) " +
                    "FROM VALIDATION_RUNS VR " +
                    ValidationRunStatusSql.LAST_STATUS_JOIN +
                    "WHERE VR.VALIDATIONSTAMPID = :validationStampId " +
                    "AND VRS.VALIDATIONRUNSTATUSID IN (:statuses)",
            params("validationStampId", validationStampId.get())
                .addValue("statuses", statuses.map { it.id }),
            Int::class.javaObjectType
        )!!
    }

    override fun newValidationRunStatus(validationRun: ValidationRun, runStatus: ValidationRunStatus): ValidationRun {
        // Saves the new status
        newValidationRunStatus(validationRun.id(), runStatus)
        // OK
        return validationRun.add(runStatus)
    }

    override fun getParentValidationRun(
        validationRunStatusId: ID,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): ValidationRun {
        // Gets the run ID
        val runId: Int = getFirstItem(
            "SELECT VALIDATIONRUNID FROM VALIDATION_RUN_STATUSES WHERE ID = :id",
            params("id", validationRunStatusId.get()),
            Int::class.javaObjectType
        )!!
        // Loads the run
        return getValidationRun(ID.of(runId), validationRunStatusService)
    }

    override fun getValidationRunStatus(
        id: ID,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): ValidationRunStatus? =
        getFirstItem(
            "SELECT * FROM VALIDATION_RUN_STATUSES WHERE ID = :id",
            params("id", id.get())
        ) { rs, _ -> toValidationRunStatus(rs, validationRunStatusService) }

    override fun saveValidationRunStatusComment(runStatus: ValidationRunStatus, comment: String) {
        namedParameterJdbcTemplate.update(
            "UPDATE VALIDATION_RUN_STATUSES SET DESCRIPTION = :description WHERE ID = :id",
            params("id", runStatus.id()).addValue("description", comment)
        )
    }

    protected fun toValidationRunStatus(
        rs: ResultSet,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): ValidationRunStatus =
        ValidationRunStatus(
            id(rs),
            readSignatureWithActor(rs),
            validationRunStatusService.apply(rs.getString("validationRunStatusId")),
            rs.getString("description")
        )

    protected fun newValidationRunStatus(validationRunId: Int, validationRunStatus: ValidationRunStatus) {
        dbCreate(
            "INSERT INTO VALIDATION_RUN_STATUSES(VALIDATIONRUNID, VALIDATIONRUNSTATUSID, CREATION, CREATOR, ACTOR, DESCRIPTION) " +
                    "VALUES (:validationRunId, :validationRunStatusId, :creation, :creator, CAST(:actor AS JSONB), :description)",
            params("validationRunId", validationRunId)
                .addValue("validationRunStatusId", validationRunStatus.statusID.id)
                .addValue("description", validationRunStatus.description)
                .addValue("creation", dateTimeForDB(validationRunStatus.signature.time))
                .addValue("creator", validationRunStatus.signature.user.name)
                .addValue("actor", writeSignatureActor(validationRunStatus.signature))
        )
    }

    protected fun toValidationRun(
        rs: ResultSet,
        buildSupplier: (ID) -> Build,
        validationStampSupplier: (ID) -> ValidationStamp,
        validationRunStatusService: Function<String, ValidationRunStatusID>,
    ): ValidationRun {
        val id = rs.getInt("id")
        // Statuses
        val statuses: List<ValidationRunStatus> = namedParameterJdbcTemplate.query(
            "SELECT * FROM VALIDATION_RUN_STATUSES WHERE VALIDATIONRUNID = :validationRunId ORDER BY CREATION DESC, ID DESC",
            params("validationRunId", id)
        ) { rs1, _ -> toValidationRunStatus(rs1, validationRunStatusService) }
        // Build & validation stamp
        val buildId = id(rs, "buildId")
        val validationStampId = id(rs, "validationStampId")
        // Run order
        val runOrder: Int = namedParameterJdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM VALIDATION_RUNS WHERE BUILDID=:buildId AND VALIDATIONSTAMPID=:validationStampId AND ID <= :id",
            params("id", id).addValue("buildId", buildId.value).addValue("validationStampId", validationStampId.value),
            Int::class.javaObjectType
        )!!
        // Run itself
        return ValidationRun.of(
            buildSupplier(buildId),
            validationStampSupplier(validationStampId),
            runOrder,
            statuses
        )
            .withId(ID.of(id))
            .withData(readValidationRunData(rs))
    }

    protected fun toPromotionLevel(rs: ResultSet, branchSupplier: (ID) -> Branch): PromotionLevel =
        PromotionLevel.of(
            branchSupplier(id(rs, "branchId")),
            NameDescription(
                rs.getString("name"),
                rs.getString("description")
            )
        ).withId(id(rs))
            .withSignature(readSignature(rs))
            .withImage(StringUtils.isNotBlank(rs.getString("imagetype")))

    protected fun toValidationStamp(
        rs: ResultSet,
        branchSupplier: (ID) -> Branch,
    ): ValidationStamp =
        ValidationStamp.of(
            branchSupplier(id(rs, "branchId")),
            NameDescription(
                rs.getString("name"),
                rs.getString("description")
            )
        ).withId(id(rs))
            .withSignature(readSignature(rs))
            .withDataType(validationDataTypeConfigRepository.readValidationDataTypeConfig<Any?>(rs))
            .withImage(StringUtils.isNotBlank(rs.getString("imagetype")))

    private fun readValidationRunData(rs: ResultSet): ValidationRunData<*>? {
        val id: String? = rs.getString("DATA_TYPE_ID")
        val json = readJson(rs, "DATA")
        return if (id == null || StringUtils.isBlank(id) || json == null) {
            null
        } else {
            val validationDataType = validationDataTypeService.getValidationDataType<Any?, Any?>(id)
            if (validationDataType != null) {
                // Parsing
                val data = validationDataType.fromJson(json)
                ValidationRunData(
                    validationDataType.descriptor,
                    data
                )
            } else {
                logger.warn("Cannot find validation data type for ID = $id")
                null
            }
        }
    }

    protected fun toBranch(rs: ResultSet, projectSupplier: (ID) -> Project): Branch {
        val projectId = id(rs, "projectId")
        val branchId = id(rs)
        return Branch.of(
            projectSupplier(projectId),
            NameDescription(
                rs.getString("name"),
                rs.getString("description")
            )
        )
            .withId(branchId)
            .withSignature(readSignature(rs))
            .withDisabled(rs.getBoolean("disabled"))
    }

    protected fun toProject(rs: ResultSet): Project =
        Project.of(
            NameDescription(
                rs.getString("name"),
                rs.getString("description")
            )
        )
            .withId(id(rs.getInt("id")))
            .withSignature(readSignature(rs))
            .withDisabled(rs.getBoolean("disabled"))
}
