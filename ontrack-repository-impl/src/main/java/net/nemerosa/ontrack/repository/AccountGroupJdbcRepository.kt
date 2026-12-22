package net.nemerosa.ontrack.repository

import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.exceptions.AccountGroupNameAlreadyDefinedException
import net.nemerosa.ontrack.model.exceptions.AccountGroupNotFoundException
import net.nemerosa.ontrack.model.security.AccountGroup
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import org.apache.commons.lang3.StringUtils
import org.springframework.dao.DuplicateKeyException
import org.springframework.dao.EmptyResultDataAccessException
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import javax.sql.DataSource

/**
 * ```
 * TABLE ACCOUNT_GROUP_LINK (
 * ACCOUNT      INTEGER NOT NULL,
 * ACCOUNTGROUP INTEGER NOT NULL
 * );
 * ```
 */
@Repository
class AccountGroupJdbcRepository(dataSource: DataSource) : AbstractJdbcRepository(dataSource), AccountGroupRepository {

    override fun findByAccount(accountId: Int): Collection<AccountGroup> =
        namedParameterJdbcTemplate.query(
            "SELECT G.* FROM ACCOUNT_GROUPS G " +
                    "INNER JOIN ACCOUNT_GROUP_LINK L ON L.ACCOUNTGROUP = G.ID " +
                    "WHERE L.ACCOUNT = :accountId",
            params("accountId", accountId)
        ) { rs, _ -> toAccountGroup(rs) }

    override fun linkAccountToGroups(accountId: Int, groupIds: Collection<Int>?) {
        // Removing existing links
        namedParameterJdbcTemplate.update(
            "DELETE FROM ACCOUNT_GROUP_LINK WHERE ACCOUNT = :accountId",
            params("accountId", accountId)
        )
        // Adding the links
        if (groupIds != null) {
            for (groupId in groupIds) {
                namedParameterJdbcTemplate.update(
                    "INSERT INTO ACCOUNT_GROUP_LINK (ACCOUNT, ACCOUNTGROUP) VALUES (:accountId, :groupId)",
                    params("accountId", accountId).addValue("groupId", groupId)
                )
            }
        }
    }

    override fun findByNameToken(token: String): List<AccountGroup> =
        namedParameterJdbcTemplate.query(
            "SELECT * FROM ACCOUNT_GROUPS WHERE LOWER(NAME) LIKE :filter ORDER BY NAME",
            params("filter", String.format("%%%s%%", StringUtils.lowerCase(token)))
        ) { rs, _ -> toAccountGroup(rs) }

    override fun findAccountGroupByName(name: String): AccountGroup? =
        getFirstItem(
            "SELECT * FROM ACCOUNT_GROUPS WHERE NAME = :name",
            params("name", name)
        ) { rs, _ -> toAccountGroup(rs) }

    private fun toAccountGroup(rs: ResultSet): AccountGroup =
        AccountGroup(
            id(rs),
            rs.getString("name"),
            rs.getString("description")
        )

    override fun findAll(): List<AccountGroup> =
        jdbcTemplate.query(
            "SELECT * FROM ACCOUNT_GROUPS ORDER BY NAME"
        ) { rs, _ -> toAccountGroup(rs) }

    override fun newAccountGroup(group: AccountGroup): AccountGroup =
        try {
            group.withId(
                ID.of(
                    dbCreate(
                        "INSERT INTO ACCOUNT_GROUPS (NAME, DESCRIPTION) " +
                                "VALUES (:name, :description)",
                        params("name", group.name)
                            .addValue("description", group.description)
                    )
                )
            )
        } catch (_: DuplicateKeyException) {
            throw AccountGroupNameAlreadyDefinedException(group.name)
        }

    override fun getById(groupId: ID): AccountGroup =
        try {
            namedParameterJdbcTemplate.queryForObject(
                "SELECT * FROM ACCOUNT_GROUPS WHERE ID = :id",
                params("id", groupId.value)
            ) { rs, _ -> toAccountGroup(rs) }
        } catch (_: EmptyResultDataAccessException) {
            throw AccountGroupNotFoundException(groupId)
        }

    override fun update(group: AccountGroup) {
        try {
            namedParameterJdbcTemplate.update(
                "UPDATE ACCOUNT_GROUPS SET NAME = :name, DESCRIPTION = :description " +
                        "WHERE ID = :id",
                params("name", group.name)
                    .addValue("description", group.description)
                    .addValue("id", group.id())
            )
        } catch (_: DuplicateKeyException) {
            throw AccountGroupNameAlreadyDefinedException(group.name)
        }
    }

    override fun delete(groupId: ID): Ack =
        Ack.one(
            namedParameterJdbcTemplate.update(
                "DELETE FROM ACCOUNT_GROUPS WHERE ID = :id",
                params("id", groupId.value)
            )
        )
}
