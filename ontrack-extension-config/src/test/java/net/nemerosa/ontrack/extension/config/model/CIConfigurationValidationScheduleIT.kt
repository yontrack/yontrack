package net.nemerosa.ontrack.extension.config.model

import net.nemerosa.ontrack.extension.config.ConfigTestSupport
import net.nemerosa.ontrack.extension.config.EnvFixtures
import net.nemerosa.ontrack.extension.general.ValidationScheduleProperty
import net.nemerosa.ontrack.extension.general.ValidationSchedulePropertyType
import net.nemerosa.ontrack.extension.scm.mock.MockSCMTester
import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.jvm.optionals.getOrNull
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * The `schedule` alias in the `properties` of a validation of the CI configuration (#2278).
 */
class CIConfigurationValidationScheduleIT : AbstractDSLTestSupport() {

    @Autowired
    private lateinit var configTestSupport: ConfigTestSupport

    @Autowired
    private lateinit var mockSCMTester: MockSCMTester

    private val configuredProjectName = uid("cfg-")

    @BeforeEach
    fun init() {
        mockSCMTester.registerRepository(configuredProjectName)
    }

    private fun configure(validation: String): Branch =
        configTestSupport.configureBranch(
            yaml = """
                version: v1
                configuration:
                  defaults:
                    branch:
                      validations:
                        soak-test:
            """.trimIndent() + "\n" + validation.trimIndent().prependIndent("              "),
            ci = "generic",
            scm = "mock",
            env = EnvFixtures.generic(configuredProjectName, scmBranch = "main"),
        )

    private fun schedule(branch: Branch): ValidationScheduleProperty? {
        val vs = structureService.findValidationStampByName(branch.project.name, branch.name, "soak-test").getOrNull()
        assertNotNull(vs, "Validation stamp has been created")
        return getProperty(vs, ValidationSchedulePropertyType::class.java)
    }

    @Test
    @AsAdminTest
    fun `Schedule as a cron string, with a description and a data type`() {
        val branch = configure(
            """
                description: Soak test
                properties:
                  schedule: "*/15 * * * *"
                tests:
                  warningIfSkipped: true
            """
        )
        assertEquals(ValidationScheduleProperty(cron = "*/15 * * * *"), schedule(branch))
        val vs = structureService.findValidationStampByName(branch.project.name, branch.name, "soak-test").getOrNull()
        assertEquals("Soak test", vs?.description)
        assertNotNull(vs?.dataType, "The data type is still configured")
    }

    @Test
    @AsAdminTest
    fun `Schedule as an object with a time zone`() {
        val branch = configure(
            """
                properties:
                  schedule:
                    cron: "0 2 * * *"
                    timeZone: Europe/Brussels
            """
        )
        assertEquals(ValidationScheduleProperty(cron = "0 2 * * *", timeZone = "Europe/Brussels"), schedule(branch))
    }

    @Test
    @AsAdminTest
    fun `Schedule using the property type name`() {
        val branch = configure(
            """
                properties:
                  ${ValidationSchedulePropertyType::class.java.name}:
                    cron: "@daily"
            """
        )
        assertEquals(ValidationScheduleProperty(cron = "@daily"), schedule(branch))
    }

    @Test
    @AsAdminTest
    fun `Schedule deleted when null`() {
        configure(
            """
                properties:
                  schedule: "*/15 * * * *"
            """
        )
        val branch = configure(
            """
                properties:
                  schedule: null
            """
        )
        assertNull(schedule(branch))
    }

    @Test
    @AsAdminTest
    fun `Invalid cron rejected`() {
        val error = kotlin.runCatching {
            configure(
                """
                    properties:
                      schedule: "H/15 * * * *"
                """
            )
        }.exceptionOrNull()
        assertNotNull(error, "The configuration is rejected")
    }
}
