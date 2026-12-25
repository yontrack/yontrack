package net.nemerosa.ontrack.extension.config.model

import net.nemerosa.ontrack.extension.config.ConfigTestSupport
import net.nemerosa.ontrack.extension.config.EnvFixtures
import net.nemerosa.ontrack.extension.general.ValidationTimeoutProperty
import net.nemerosa.ontrack.extension.general.ValidationTimeoutPropertyType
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

/**
 * The `timeout` alias in the `properties` of a validation of the CI configuration (#2292).
 */
class CIConfigurationValidationTimeoutIT : AbstractDSLTestSupport() {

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
                        integration-tests:
            """.trimIndent() + "\n" + validation.trimIndent().prependIndent("              "),
            ci = "generic",
            scm = "mock",
            env = EnvFixtures.generic(configuredProjectName, scmBranch = "main"),
        )

    private fun timeout(branch: Branch): ValidationTimeoutProperty? {
        val vs = structureService.findValidationStampByName(branch.project.name, branch.name, "integration-tests")
            .getOrNull()
        assertNotNull(vs, "Validation stamp has been created")
        return getProperty(vs, ValidationTimeoutPropertyType::class.java)
    }

    @Test
    @AsAdminTest
    fun `Timeout as a shorthand duration`() {
        val branch = configure(
            """
                properties:
                  timeout: 90m
            """
        )
        assertEquals(ValidationTimeoutProperty(90), timeout(branch))
    }

    @Test
    @AsAdminTest
    fun `Timeout as an ISO duration`() {
        val branch = configure(
            """
                properties:
                  timeout: PT1H30M
            """
        )
        assertEquals(ValidationTimeoutProperty(90), timeout(branch))
    }

    @Test
    @AsAdminTest
    fun `Timeout as a number of seconds`() {
        val branch = configure(
            """
                properties:
                  timeout: 5400
            """
        )
        assertEquals(ValidationTimeoutProperty(90), timeout(branch))
    }

    @Test
    @AsAdminTest
    fun `Invalid timeout rejected`() {
        val error = kotlin.runCatching {
            configure(
                """
                    properties:
                      timeout: soon
                """
            )
        }.exceptionOrNull()
        assertNotNull(error, "The configuration is rejected")
    }
}
