package net.nemerosa.ontrack.model.security

import java.security.Principal

interface AuthenticatedUser : AuthorisationsCheck, Principal {

    val account: Account?
    val groups: List<AuthorizedGroup>
    val assignedGroups: List<AccountGroup>
    val mappedGroups: List<AccountGroup>
    val idpGroups: List<String>

    /**
     * Why this user is read-only, `null` when it is not. It stays set inside `asAdmin`, where the
     * functions are all granted.
     */
    val readOnly: ReadOnlyStatus? get() = null

    /**
     * Name of the read-only token this call is authenticated with, `null` otherwise - including
     * when the user was narrowed to read-only by the code, see [readOnly]. It stays set inside
     * `asAdmin`, where the functions are all granted.
     */
    val readOnlyTokenName: String? get() = readOnly?.tokenName

}
