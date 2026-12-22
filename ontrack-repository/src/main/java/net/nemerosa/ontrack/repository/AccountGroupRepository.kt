package net.nemerosa.ontrack.repository

import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.security.AccountGroup
import net.nemerosa.ontrack.model.structure.ID

interface AccountGroupRepository {

    fun findByAccount(accountId: Int): Collection<AccountGroup>

    fun findAll(): List<AccountGroup>

    fun newAccountGroup(group: AccountGroup): AccountGroup

    fun getById(groupId: ID): AccountGroup

    fun update(group: AccountGroup)

    fun delete(groupId: ID): Ack

    fun linkAccountToGroups(accountId: Int, groupIds: Collection<Int>?)

    fun findByNameToken(token: String): List<AccountGroup>

    /**
     * Finds an account group using its name only.
     */
    fun findAccountGroupByName(name: String): AccountGroup?
}
