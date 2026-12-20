package net.nemerosa.ontrack.model.security

/**
 * Service used to store and restore an authentication across boundaries (like queuing)
 */
interface AuthenticationStorageService {

    /**
     * Gets the ID of the current authentication so that it can be restored later on.
     *
     * Fails if no authentication is available.
     */
    fun getAccountId(): String

    /**
     * Gets the actor of the current authentication so that it can be restored later on.
     *
     * Fails if no authentication is available.
     */
    fun getActor(): Actor

    /**
     * Gets the read-only status of the current authentication so that it can be restored later on,
     * `null` when it is not read-only.
     */
    fun getReadOnly(): ReadOnlyStatus?

    /**
     * Given an account ID, executes some code with the associated account ID, not read-only.
     *
     * @see withAccountId
     */
    fun withAccountId(accountId: String, actor: Actor?, code: () -> Unit) =
        withAccountId(accountId, actor, readOnly = null, code)

    /**
     * Given an account ID, executes some code with the associated account ID.
     *
     * @param accountId Account ID, as given by [getAccountId]
     * @param actor Actor, as given by [getActor]. When null, or when it is not the actor of this
     * account, the code runs as the account acting as system ([Actor.degraded]), or as the system
     * for a run-as administrator.
     * @param readOnly Read-only status, as given by [getReadOnly]. When null, the code is not
     * read-only.
     * @param code Code to run
     */
    fun withAccountId(accountId: String, actor: Actor?, readOnly: ReadOnlyStatus?, code: () -> Unit)

    companion object {
        /**
         * ID of the run-as administrator, the same for every Yontrack process, so that a message
         * dispatched as the system by one process is processed as the system by another.
         *
         * Angle brackets cannot appear in an unquoted email address, so no account can have
         * this ID as its email.
         */
        const val RUN_AS_ADMINISTRATOR_ACCOUNT_ID = "<system>"
    }
}