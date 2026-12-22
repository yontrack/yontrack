package net.nemerosa.ontrack.repository

import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.AccountGroup
import net.nemerosa.ontrack.model.security.GlobalRole
import net.nemerosa.ontrack.model.security.ProjectRole
import net.nemerosa.ontrack.model.security.ProjectRoleAssociation
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import org.springframework.stereotype.Repository
import java.util.Optional
import java.util.function.BiFunction
import java.util.function.Function
import javax.sql.DataSource

@Repository
class RoleJdbcRepository(dataSource: DataSource) : AbstractJdbcRepository(dataSource), RoleRepository {

    override fun findGlobalRolesByAccount(accountId: Int): List<String> =
        namedParameterJdbcTemplate.queryForList(
            "SELECT ROLE FROM GLOBAL_AUTHORIZATIONS WHERE ACCOUNT = :accountId ORDER BY ROLE",
            params("accountId", accountId),
            String::class.java
        ).filterNotNull()

    override fun findGlobalRolesByGroup(groupId: Int): List<String> =
        namedParameterJdbcTemplate.queryForList(
            "SELECT ROLE FROM GROUP_GLOBAL_AUTHORIZATIONS WHERE ACCOUNTGROUP = :groupId ORDER BY ROLE",
            params("groupId", groupId),
            String::class.java
        ).filterNotNull()

    override fun grantGlobalRoleForAccount(accountId: Int, role: String): Ack {
        namedParameterJdbcTemplate.update(
            "INSERT INTO GLOBAL_AUTHORIZATIONS (ACCOUNT, ROLE) VALUES (:accountId, :role) " +
                    "ON CONFLICT DO NOTHING",
            params("accountId", accountId).addValue("role", role)
        )
        return Ack.OK
    }

    override fun grantGlobalRoleForGroup(accountGroupId: Int, role: String): Ack {
        namedParameterJdbcTemplate.update(
            "INSERT INTO GROUP_GLOBAL_AUTHORIZATIONS (ACCOUNTGROUP, ROLE) VALUES (:groupId, :role) " +
                    "ON CONFLICT DO NOTHING",
            params("groupId", accountGroupId).addValue("role", role)
        )
        return Ack.OK
    }

    override fun revokeGlobalRoleForAccount(accountId: Int, role: String): Ack =
        Ack.one(
            namedParameterJdbcTemplate.update(
                "DELETE FROM GLOBAL_AUTHORIZATIONS WHERE ACCOUNT = :accountId AND ROLE = :role",
                params("accountId", accountId).addValue("role", role)
            )
        )

    override fun revokeGlobalRoleForGroup(accountGroupId: Int, role: String): Ack =
        Ack.one(
            namedParameterJdbcTemplate.update(
                "DELETE FROM GROUP_GLOBAL_AUTHORIZATIONS WHERE ACCOUNTGROUP = :groupId AND ROLE = :role",
                params("groupId", accountGroupId).addValue("role", role)
            )
        )

    override fun deleteGlobalRoleForAccount(accountId: Int): Ack =
        // Several roles may be removed at once
        Ack.validate(
            namedParameterJdbcTemplate.update(
                "DELETE FROM GLOBAL_AUTHORIZATIONS WHERE ACCOUNT = :accountId",
                params("accountId", accountId)
            ) > 0
        )

    override fun deleteGlobalRoleForGroup(groupId: Int): Ack =
        // Several roles may be removed at once
        Ack.validate(
            namedParameterJdbcTemplate.update(
                "DELETE FROM GROUP_GLOBAL_AUTHORIZATIONS WHERE ACCOUNTGROUP = :groupId",
                params("groupId", groupId)
            ) > 0
        )

    override fun saveProjectRoleForAccount(projectId: Int, accountId: Int, role: String): Ack {
        namedParameterJdbcTemplate.update(
            "DELETE FROM PROJECT_AUTHORIZATIONS WHERE ACCOUNT = :accountId AND PROJECT = :projectId",
            params("accountId", accountId).addValue("projectId", projectId)
        )
        return Ack.one(
            namedParameterJdbcTemplate.update(
                "INSERT INTO PROJECT_AUTHORIZATIONS (PROJECT, ACCOUNT, ROLE) VALUES (:projectId, :accountId, :role)",
                params("accountId", accountId).addValue("role", role).addValue("projectId", projectId)
            )
        )
    }

    override fun saveProjectRoleForGroup(projectId: Int, accountGroupId: Int, role: String): Ack {
        namedParameterJdbcTemplate.update(
            "DELETE FROM GROUP_PROJECT_AUTHORIZATIONS WHERE ACCOUNTGROUP = :groupId AND PROJECT = :projectId",
            params("groupId", accountGroupId).addValue("projectId", projectId)
        )
        return Ack.one(
            namedParameterJdbcTemplate.update(
                "INSERT INTO GROUP_PROJECT_AUTHORIZATIONS (PROJECT, ACCOUNTGROUP, ROLE) VALUES (:projectId, :groupId, :role)",
                params("groupId", accountGroupId).addValue("role", role).addValue("projectId", projectId)
            )
        )
    }

    override fun grantProjectRoleForAccount(projectId: Int, accountId: Int, role: String): Ack {
        namedParameterJdbcTemplate.update(
            "INSERT INTO PROJECT_AUTHORIZATIONS (PROJECT, ACCOUNT, ROLE) VALUES (:projectId, :accountId, :role) " +
                    "ON CONFLICT DO NOTHING",
            params("accountId", accountId).addValue("role", role).addValue("projectId", projectId)
        )
        return Ack.OK
    }

    override fun grantProjectRoleForGroup(projectId: Int, accountGroupId: Int, role: String): Ack {
        namedParameterJdbcTemplate.update(
            "INSERT INTO GROUP_PROJECT_AUTHORIZATIONS (PROJECT, ACCOUNTGROUP, ROLE) VALUES (:projectId, :groupId, :role) " +
                    "ON CONFLICT DO NOTHING",
            params("groupId", accountGroupId).addValue("role", role).addValue("projectId", projectId)
        )
        return Ack.OK
    }

    override fun revokeProjectRoleForAccount(projectId: Int, accountId: Int, role: String): Ack =
        Ack.one(
            namedParameterJdbcTemplate.update(
                "DELETE FROM PROJECT_AUTHORIZATIONS WHERE ACCOUNT = :accountId AND PROJECT = :projectId AND ROLE = :role",
                params("accountId", accountId).addValue("projectId", projectId).addValue("role", role)
            )
        )

    override fun revokeProjectRoleForGroup(projectId: Int, accountGroupId: Int, role: String): Ack =
        Ack.one(
            namedParameterJdbcTemplate.update(
                "DELETE FROM GROUP_PROJECT_AUTHORIZATIONS WHERE ACCOUNTGROUP = :groupId AND PROJECT = :projectId AND ROLE = :role",
                params("groupId", accountGroupId).addValue("projectId", projectId).addValue("role", role)
            )
        )

    override fun deleteProjectRoleForAccount(projectId: Int, accountId: Int): Ack =
        // Several roles may be removed at once
        Ack.validate(
            namedParameterJdbcTemplate.update(
                "DELETE FROM PROJECT_AUTHORIZATIONS WHERE ACCOUNT = :accountId AND PROJECT = :projectId",
                params("accountId", accountId).addValue("projectId", projectId)
            ) > 0
        )

    override fun deleteProjectRoleForGroup(projectId: Int, accountGroupId: Int): Ack =
        // Several roles may be removed at once
        Ack.validate(
            namedParameterJdbcTemplate.update(
                "DELETE FROM GROUP_PROJECT_AUTHORIZATIONS WHERE ACCOUNTGROUP = :accountGroupId AND PROJECT = :projectId",
                params("accountGroupId", accountGroupId).addValue("projectId", projectId)
            ) > 0
        )

    override fun findAccountGroupsByGlobalRole(
        globalRole: GlobalRole,
        accountGroupLoader: Function<ID, AccountGroup>,
    ): Collection<AccountGroup> =
        namedParameterJdbcTemplate.query(
            "SELECT G.* FROM ACCOUNT_GROUPS G " +
                    "INNER JOIN GROUP_GLOBAL_AUTHORIZATIONS A " +
                    "ON A.ACCOUNTGROUP = G.ID " +
                    "WHERE A.ROLE = :role " +
                    "ORDER BY G.NAME",
            params("role", globalRole.id)
        ) { rs, _ -> accountGroupLoader.apply(id(rs)) }

    override fun findAccountsByGlobalRole(
        globalRole: GlobalRole,
        accountLoader: Function<ID, Account>,
    ): Collection<Account> =
        namedParameterJdbcTemplate.query(
            "SELECT G.* FROM ACCOUNTS G " +
                    "INNER JOIN GLOBAL_AUTHORIZATIONS A " +
                    "ON A.ACCOUNT = G.ID " +
                    "WHERE A.ROLE = :role " +
                    "ORDER BY G.EMAIL",
            params("role", globalRole.id)
        ) { rs, _ -> accountLoader.apply(id(rs)) }

    override fun findAccountGroupsByProjectRole(
        project: Project,
        projectRole: ProjectRole,
        accountGroupLoader: Function<ID, AccountGroup>,
    ): Collection<AccountGroup> =
        namedParameterJdbcTemplate.query(
            "SELECT G.* FROM ACCOUNT_GROUPS G " +
                    "INNER JOIN GROUP_PROJECT_AUTHORIZATIONS A " +
                    "ON A.ACCOUNTGROUP = G.ID " +
                    "WHERE A.ROLE = :role " +
                    "AND A.PROJECT = :project " +
                    "ORDER BY G.NAME",
            params("role", projectRole.id).addValue("project", project.id())
        ) { rs, _ -> accountGroupLoader.apply(id(rs)) }

    override fun findAccountsByProjectRole(
        project: Project,
        projectRole: ProjectRole,
        accountLoader: Function<ID, Account>,
    ): Collection<Account> =
        namedParameterJdbcTemplate.query(
            "SELECT G.* FROM ACCOUNTS G " +
                    "INNER JOIN PROJECT_AUTHORIZATIONS A " +
                    "ON A.ACCOUNT = G.ID " +
                    "WHERE A.ROLE = :role " +
                    "AND A.PROJECT = :project " +
                    "ORDER BY G.EMAIL",
            params("role", projectRole.id).addValue("project", project.id())
        ) { rs, _ -> accountLoader.apply(id(rs)) }

    override fun findProjectRoleAssociationsByAccount(
        accountId: Int,
        projectRoleAssociationMapper: BiFunction<Int, String, Optional<ProjectRoleAssociation>>,
    ): Collection<ProjectRoleAssociation> =
        namedParameterJdbcTemplate.query(
            "SELECT PROJECT, ROLE FROM PROJECT_AUTHORIZATIONS WHERE ACCOUNT = :accountId",
            params("accountId", accountId)
        ) { rs, _ ->
            projectRoleAssociationMapper.apply(
                rs.getInt("project"),
                rs.getString("role")
            )
        }.presentOnes()

    override fun findProjectRoleAssociationsByAccount(
        accountId: Int,
        projectId: Int,
        projectRoleAssociationMapper: BiFunction<Int, String, Optional<ProjectRoleAssociation>>,
    ): Collection<ProjectRoleAssociation> =
        namedParameterJdbcTemplate.query(
            "SELECT PROJECT, ROLE FROM PROJECT_AUTHORIZATIONS WHERE ACCOUNT = :accountId AND PROJECT = :projectId ORDER BY ROLE",
            params("accountId", accountId).addValue("projectId", projectId)
        ) { rs, _ ->
            projectRoleAssociationMapper.apply(
                rs.getInt("project"),
                rs.getString("role")
            )
        }.presentOnes()

    override fun findProjectRoleAssociationsByGroup(
        groupId: Int,
        projectRoleAssociationMapper: BiFunction<Int, String, Optional<ProjectRoleAssociation>>,
    ): Collection<ProjectRoleAssociation> =
        namedParameterJdbcTemplate.query(
            "SELECT PROJECT, ROLE FROM GROUP_PROJECT_AUTHORIZATIONS WHERE ACCOUNTGROUP = :groupId",
            params("groupId", groupId)
        ) { rs, _ ->
            projectRoleAssociationMapper.apply(
                rs.getInt("project"),
                rs.getString("role")
            )
        }.presentOnes()

    override fun findProjectRoleAssociationsByGroup(
        groupId: Int,
        projectId: Int,
        projectRoleAssociationMapper: BiFunction<Int, String, Optional<ProjectRoleAssociation>>,
    ): Collection<ProjectRoleAssociation> =
        namedParameterJdbcTemplate.query(
            "SELECT PROJECT, ROLE FROM GROUP_PROJECT_AUTHORIZATIONS WHERE ACCOUNTGROUP = :groupId AND PROJECT = :projectId ORDER BY ROLE",
            params("groupId", groupId).addValue("projectId", projectId)
        ) { rs, _ ->
            projectRoleAssociationMapper.apply(
                rs.getInt("project"),
                rs.getString("role")
            )
        }.presentOnes()

    override fun saveGlobalRoleForAccount(accountId: Int, role: String): Ack {
        namedParameterJdbcTemplate.update(
            "DELETE FROM GLOBAL_AUTHORIZATIONS WHERE ACCOUNT = :accountId",
            params("accountId", accountId)
        )
        return Ack.one(
            namedParameterJdbcTemplate.update(
                "INSERT INTO GLOBAL_AUTHORIZATIONS (ACCOUNT, ROLE) VALUES (:accountId, :role)",
                params("accountId", accountId).addValue("role", role)
            )
        )
    }

    override fun saveGlobalRoleForGroup(accountGroupId: Int, role: String): Ack {
        namedParameterJdbcTemplate.update(
            "DELETE FROM GROUP_GLOBAL_AUTHORIZATIONS WHERE ACCOUNTGROUP = :groupId",
            params("groupId", accountGroupId)
        )
        return Ack.one(
            namedParameterJdbcTemplate.update(
                "INSERT INTO GROUP_GLOBAL_AUTHORIZATIONS (ACCOUNTGROUP, ROLE) VALUES (:groupId, :role)",
                params("groupId", accountGroupId).addValue("role", role)
            )
        )
    }

    private fun List<Optional<ProjectRoleAssociation>>.presentOnes(): List<ProjectRoleAssociation> =
        filter { it.isPresent }.map { it.get() }
}
