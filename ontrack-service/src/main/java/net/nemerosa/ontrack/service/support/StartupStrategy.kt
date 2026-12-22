package net.nemerosa.ontrack.service.support

import net.nemerosa.ontrack.model.support.OntrackConfigProperties
import net.nemerosa.ontrack.model.support.StartupService
import org.flywaydb.core.Flyway
import org.flywaydb.core.api.MigrationInfo
import org.flywaydb.core.api.configuration.Configuration
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy
import org.springframework.context.ApplicationContext
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import java.sql.Connection
import java.sql.SQLException
import java.util.function.IntConsumer
import javax.sql.DataSource

/**
 * Migrates the database at startup, then starts the [StartupService]s.
 *
 * The migrations run in two phases (#2057): the expand migrations of `db/migration` always,
 * then the contract migrations of `db/contract`, according to
 * `ontrack.config.database.contract-migrations`. With
 * `ontrack.config.database.run-contract-and-exit`, the application runs both and exits, before
 * any startup service and before the web server listens.
 *
 * The startup services run under one advisory lock (#2087), so that replicas starting together run
 * them one at a time: what they write must stay idempotent.
 *
 * @property contractLocations Locations of the contract migrations
 * @property exit Exits the application with a code, in the `run-contract-and-exit` mode
 *
 * @see ContractMigrations
 */
@Component
class StartupStrategy internal constructor(
    private val applicationContext: ApplicationContext,
    private val database: OntrackConfigProperties.DatabaseProperties,
    private val contractLocations: List<String>,
    private val exit: IntConsumer,
) : FlywayMigrationStrategy {

    @Autowired
    constructor(applicationContext: ApplicationContext, ontrackConfigProperties: OntrackConfigProperties) : this(
        applicationContext,
        ontrackConfigProperties.database,
        listOf(ContractMigrations.LOCATION),
        IntConsumer { code -> System.exit(code) },
    )

    private val logger: Logger = LoggerFactory.getLogger(StartupStrategy::class.java)

    override fun migrate(flyway: Flyway) {
        // Old schema histories carry a migration type which Flyway no longer knows
        relabelSpringJdbcMigrations(flyway)

        // Only the migrations, then exiting
        if (database.runContractAndExit) {
            runContractAndExit(flyway)
            return
        }

        // Migrating the database
        migrateExpand(flyway)
        val contract = ContractMigrations.flyway(flyway, contractLocations)
        if (database.contractMigrations == OntrackConfigProperties.ContractMigrationsMode.STARTUP) {
            migrateContract(contract)
        } else {
            val pending = contract.info().pending().map { describe(it) }
            logger.info("[database] Contract migrations deferred, {} pending: {}", pending.size, pending)
        }

        // Startup services, one replica at a time
        runStartupServices(flyway.configuration.dataSource)
    }

    /**
     * Runs the [StartupService]s, in order, under the advisory lock of the startup phase
     * (#2087): replicas starting together run them one at a time, the others waiting for the lock.
     *
     * The lock is a session-level one, held by a connection of its own for the whole phase, and
     * released at its end, failed or not. A replica which dies holding it releases it with its
     * session.
     */
    private fun runStartupServices(dataSource: DataSource) {
        // Getting the startup services
        val startupServices = applicationContext.getBeansOfType(StartupService::class.java).values
            // ... order them by starting number
            .sortedBy { it.startupOrder() }

        // Logging
        logger.info("List of startup services...")
        startupServices.forEach { startupService ->
            logger.info("[{}] {}", startupService.startupOrder(), startupService.name)
        }

        try {
            dataSource.connection.use { connection ->
                lock(connection)
                try {
                    // Startup services
                    logger.info("Starting startup services...")
                    startupServices.forEach { startupService ->
                        logger.info("Starting [{}] {}", startupService.startupOrder(), startupService.name)
                        startupService.start()
                    }
                } finally {
                    unlock(connection)
                }
            }
        } catch (ex: SQLException) {
            throw IllegalStateException("[startup] Failure on the startup lock", ex)
        }
    }

    private fun lock(connection: Connection) {
        // The lock is held by the session, not by a transaction
        connection.autoCommit = true
        if (!callLockFunction(connection, "pg_try_advisory_lock")) {
            logger.info("[startup] Another instance is running its startup services, waiting for it...")
            connection.prepareStatement("SELECT pg_advisory_lock(?, ?)").use { statement ->
                statement.setInt(1, LOCK_CLASS)
                statement.setInt(2, LOCK_KEY)
                // pg_advisory_lock returns void: the row is read and ignored
                statement.executeQuery().close()
            }
        }
        logger.info("[startup] Startup lock acquired")
    }

    /**
     * Releases the lock. Should this fail, the session is ended instead, which releases it: back
     * in its pool, the connection would keep it.
     */
    private fun unlock(connection: Connection) {
        try {
            if (callLockFunction(connection, "pg_advisory_unlock")) {
                logger.info("[startup] Startup lock released")
            } else {
                logger.warn("[startup] The startup lock was not held when releasing it")
            }
        } catch (ex: SQLException) {
            logger.error("[startup] Cannot release the startup lock, ending the session instead", ex)
            connection.abort { it.run() }
        }
    }

    /**
     * Runs the pending expand migrations - none, after an upgrade whose new version has started -
     * then the pending contract migrations, and exits with 0, or with 1 when a migration fails.
     */
    private fun runContractAndExit(flyway: Flyway) {
        val code = try {
            logger.info("[database] Running the contract migrations, then exiting")
            migrateExpand(flyway)
            migrateContract(ContractMigrations.flyway(flyway, contractLocations))
            logger.info("[database] Contract migrations done, exiting")
            0
        } catch (ex: RuntimeException) {
            logger.error("[database] Contract migrations failed, exiting", ex)
            1
        }
        exit.accept(code)
    }

    private fun migrateExpand(flyway: Flyway) {
        logger.info("Migrating the database...")
        val result = flyway.migrate()
        logger.info("[database] Expand migrations applied: {}", result.migrationsExecuted)
    }

    private fun migrateContract(contract: Flyway) {
        logger.info("[database] Running the contract migrations...")
        val result = contract.migrate()
        if (result.migrations.isEmpty()) {
            logger.info("[database] Contract migrations: none pending")
        } else {
            result.migrations.forEach { migration ->
                logger.info("[database] Contract migration applied: V{} - {}", migration.version, migration.description)
            }
        }
    }

    /**
     * Old Flyway versions recorded the Java migrations as `SPRING_JDBC`, which the Flyway of
     * Yontrack 6.0 (12.4) refuses: they are relabelled as `JDBC`, the type it gives them now (#2050).
     * Flyway 12.11 (Boot 4.2, #2262) accepts them again, and the relabelling stays so that the history is
     * the same for both. The Flyway of 5.x reads `JDBC` too.
     */
    private fun relabelSpringJdbcMigrations(flyway: Flyway) {
        val configuration = flyway.configuration
        val table = historyTable(configuration)
        val jdbc = JdbcTemplate(configuration.dataSource)
        // A new installation has no schema history yet
        val exists = jdbc.queryForObject("SELECT TO_REGCLASS(?) IS NOT NULL", Boolean::class.java, table)
        if (exists == true) {
            val count = jdbc.update("UPDATE $table SET type = 'JDBC' WHERE type = 'SPRING_JDBC'")
            if (count > 0) {
                logger.info("Relabelled {} SPRING_JDBC migration(s) of {} as JDBC", count, table)
            }
        }
    }

    companion object {

        /**
         * First key of the advisory lock of the startup phase, the second being [LOCK_KEY]:
         * "STRT" in ASCII — next to the locks on the trails ("TRAI"), on the blobs of the evidence
         * ("EVID"), on the reconciliation of the jobs ("JOBS") and on the processing of the auto-versioning
         * orders ("AVQU", "AVMG").
         */
        const val LOCK_CLASS: Int = 0x53545254

        /**
         * Second key of the advisory lock of the startup phase: there is only one.
         */
        const val LOCK_KEY: Int = 0

        /**
         * Calls an advisory lock function returning a boolean on the lock of the startup phase.
         */
        private fun callLockFunction(connection: Connection, function: String): Boolean =
            connection.prepareStatement("SELECT $function(?, ?)").use { statement ->
                statement.setInt(1, LOCK_CLASS)
                statement.setInt(2, LOCK_KEY)
                statement.executeQuery().use { rs ->
                    rs.next() && rs.getBoolean(1)
                }
            }

        private fun describe(info: MigrationInfo): String = "V${info.version} - ${info.description}"

        /**
         * Qualified name of the schema history table, quoted as Flyway quotes it.
         */
        private fun historyTable(configuration: Configuration): String {
            val table = quote(configuration.table)
            var schema: String? = configuration.defaultSchema
            if (schema == null && configuration.schemas.isNotEmpty()) {
                schema = configuration.schemas[0]
            }
            return if (schema != null) "${quote(schema)}.$table" else table
        }

        private fun quote(identifier: String): String = "\"" + identifier.replace("\"", "\"\"") + "\""
    }
}
