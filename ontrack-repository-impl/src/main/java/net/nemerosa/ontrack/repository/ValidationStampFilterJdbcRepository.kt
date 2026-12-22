package net.nemerosa.ontrack.repository

import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.exceptions.ValidationStampFilterNameAlreadyDefinedException
import net.nemerosa.ontrack.model.exceptions.ValidationStampFilterNotFoundException
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.structure.ValidationStampFilter
import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import org.apache.commons.lang3.StringUtils
import org.springframework.dao.EmptyResultDataAccessException
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.util.Optional
import javax.sql.DataSource

@Repository
class ValidationStampFilterJdbcRepository(
    dataSource: DataSource,
    private val structureRepository: StructureRepository,
) : AbstractJdbcRepository(dataSource), ValidationStampFilterRepository {

    override val globalValidationStampFilters: List<ValidationStampFilter>
        get() = namedParameterJdbcTemplate.query(
            "SELECT * FROM VALIDATION_STAMP_FILTERS WHERE PROJECT IS NULL AND BRANCH IS NULL",
            noParams()
        ) { rs, _ -> toValidationStampFilter(rs, { null }, { null }) }

    override fun getProjectValidationStampFilters(project: Project): List<ValidationStampFilter> =
        namedParameterJdbcTemplate.query(
            "SELECT * FROM VALIDATION_STAMP_FILTERS WHERE PROJECT = :project AND BRANCH IS NULL",
            params("project", project.id())
        ) { rs, _ -> toValidationStampFilter(rs, { project }, { null }) }

    override fun getBranchValidationStampFilters(branch: Branch): List<ValidationStampFilter> =
        namedParameterJdbcTemplate.query(
            "SELECT * FROM VALIDATION_STAMP_FILTERS WHERE PROJECT IS NULL AND BRANCH = :branch",
            params("branch", branch.id())
        ) { rs, _ -> toValidationStampFilter(rs, { null }, { branch }) }

    override fun getValidationStampFilterByName(branch: Branch, name: String): Optional<ValidationStampFilter> {
        // Branch first
        var o: Optional<ValidationStampFilter> = getOptional(
            "SELECT * FROM VALIDATION_STAMP_FILTERS WHERE PROJECT IS NULL AND BRANCH = :branch AND NAME = :name",
            params("branch", branch.id()).addValue("name", name)
        ) { rs, _ -> toValidationStampFilter(rs, { null }, { branch }) }
        // ... then project
        if (!o.isPresent) {
            o = getOptional(
                "SELECT * FROM VALIDATION_STAMP_FILTERS WHERE PROJECT = :project AND BRANCH IS NULL AND NAME = :name",
                params("project", branch.project.id()).addValue("name", name)
            ) { rs, _ -> toValidationStampFilter(rs, { branch.project }, { null }) }
        }
        // ... the global
        if (!o.isPresent) {
            o = getOptional(
                "SELECT * FROM VALIDATION_STAMP_FILTERS WHERE PROJECT IS NULL AND BRANCH IS NULL AND NAME = :name",
                params("name", name)
            ) { rs, _ -> toValidationStampFilter(rs, { null }, { null }) }
        }
        // OK
        return o
    }

    override fun newValidationStampFilter(filter: ValidationStampFilter): ValidationStampFilter {
        // Check unicity
        checkUnicity(filter)
        // Creation
        val id = dbCreate(
            "INSERT INTO VALIDATION_STAMP_FILTERS(NAME, PROJECT, BRANCH, VSNAMES) VALUES (:name, :project, :branch, :vsNames)",
            params("name", filter.name)
                .addValue("project", filter.project?.id())
                .addValue("branch", filter.branch?.id())
                .addValue("vsNames", saveVsNames(filter.vsNames))
        )
        // Returns with ID
        return filter.withId(id(id))
    }

    /**
     * Note: in H2, null columns are not taken into account in the index
     */
    private fun checkUnicity(filter: ValidationStampFilter) {
        // Check project vs branch
        if (filter.project != null && filter.branch != null) {
            throw IllegalStateException("Filter cannot be associated with both a project and a branch.")
        }
        // Gets the existing filter for the name in this scope
        val params = params("name", filter.name)
            .addValue("project", filter.project?.id())
            .addValue("branch", filter.branch?.id())
            .addValue("id", if (filter.id.isSet) filter.id() else null)
        // Branch
        var sql = if (filter.branch != null) {
            "SELECT ID FROM VALIDATION_STAMP_FILTERS WHERE PROJECT IS NULL AND BRANCH = :branch AND NAME = :name"
        }
        // Project
        else if (filter.project != null) {
            "SELECT ID FROM VALIDATION_STAMP_FILTERS WHERE PROJECT = :project AND BRANCH IS NULL AND NAME = :name"
        }
        // Global
        else {
            "SELECT ID FROM VALIDATION_STAMP_FILTERS WHERE PROJECT IS NULL AND BRANCH IS NULL AND NAME = :name"
        }
        // ID
        if (filter.id.isSet) {
            sql += " AND ID <> :id"
        }
        // Check
        val o: Optional<Int> = getOptional(
            sql,
            params,
            Int::class.javaObjectType
        )
        if (o.isPresent) {
            throw ValidationStampFilterNameAlreadyDefinedException(filter.name)
        }
    }

    override fun saveValidationStampFilter(filter: ValidationStampFilter) {
        checkUnicity(filter)
        namedParameterJdbcTemplate.update(
            "UPDATE VALIDATION_STAMP_FILTERS SET NAME = :name, PROJECT = :project, BRANCH = :branch, VSNAMES = :vsNames WHERE ID = :id",
            params("name", filter.name)
                .addValue("project", filter.project?.id())
                .addValue("branch", filter.branch?.id())
                .addValue("vsNames", saveVsNames(filter.vsNames))
                .addValue("id", filter.id())
        )
    }

    override fun deleteValidationStampFilter(filterId: ID): Ack =
        Ack.one(
            namedParameterJdbcTemplate.update(
                "DELETE FROM VALIDATION_STAMP_FILTERS WHERE ID = :id",
                params("id", filterId.value)
            )
        )

    override fun getValidationStampFilter(filterId: ID): ValidationStampFilter =
        try {
            namedParameterJdbcTemplate.queryForObject(
                "SELECT * FROM VALIDATION_STAMP_FILTERS WHERE ID = :id",
                params("id", filterId.value)
            ) { rs, _ ->
                toValidationStampFilter(
                    rs,
                    { pid -> if (pid != null) structureRepository.getProject(ID.of(pid)) else null },
                    { bid -> if (bid != null) structureRepository.getBranch(ID.of(bid)) else null }
                )
            }
        } catch (_: EmptyResultDataAccessException) {
            throw ValidationStampFilterNotFoundException(filterId)
        }

    override fun shareValidationStampFilter(filter: ValidationStampFilter, project: Project): ValidationStampFilter {
        val newFilter = filter.withProject(project).withBranch(null)
        saveValidationStampFilter(newFilter)
        return newFilter
    }

    override fun shareValidationStampFilter(filter: ValidationStampFilter): ValidationStampFilter {
        val newFilter = filter.withProject(null).withBranch(null)
        saveValidationStampFilter(newFilter)
        return newFilter
    }

    private fun toValidationStampFilter(
        rs: ResultSet,
        projectLoader: (Int?) -> Project?,
        branchLoader: (Int?) -> Branch?,
    ): ValidationStampFilter =
        ValidationStampFilter(
            id(rs),
            rs.getString("NAME"),
            loadVsNames(rs.getString("VSNAMES")),
            projectLoader(rs.getObject("PROJECT", Int::class.javaObjectType)),
            branchLoader(rs.getObject("BRANCH", Int::class.javaObjectType))
        )

    private fun loadVsNames(vsNames: String?): List<String> =
        if (StringUtils.isNotBlank(vsNames)) {
            // Parses as JSON list
            val json = readJson(vsNames)
            if (json != null && json.isArray) {
                val values = ArrayList<String>()
                for (node in json) {
                    values.add(node.asString())
                }
                values
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }

    private fun saveVsNames(vsNames: List<String>?): String? =
        if (vsNames == null) {
            null
        } else {
            writeJson(vsNames)
        }
}
