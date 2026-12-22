package net.nemerosa.ontrack.model.support

/**
 * Implement this interface and declare the implementation as a `@Component`
 * if you want to execute some code at start-up, after the database has been initialized
 * or migrated.
 */
interface StartupService {

    /**
     * Display name (used for tracing information)
     */
    val name: String

    /**
     * Services can be ordered
     */
    fun startupOrder(): Int

    /**
     * Starts the service
     */
    fun start()

    companion object {
        const val SYSTEM = 1
        const val SYSTEM_REGISTRATION = 50
        const val JOB_REGISTRATION = 100
    }

}
