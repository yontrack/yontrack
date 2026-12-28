package net.nemerosa.ontrack.kdsl.acceptance.tests.core

import net.nemerosa.ontrack.kdsl.acceptance.tests.AbstractACCDSLTestSupport
import net.nemerosa.ontrack.kdsl.spec.extension.scm.AgentMarkerPattern
import net.nemerosa.ontrack.kdsl.spec.extension.scm.AgentMarkersSettings
import net.nemerosa.ontrack.kdsl.spec.extension.scm.agentMarkers
import net.nemerosa.ontrack.kdsl.spec.settings.settings
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * Settings read and saved through `/graphql` only - the one path of the API that an instance
 * deployed by the chart routes to the backend, along with the audit trail, and the one the demo
 * seed uses for them.
 */
class ACCSettingsGraphQL : AbstractACCDSLTestSupport() {

    @Test
    fun `Settings saved through GraphQL are read back through GraphQL`() {
        val settings = ontrack.settings.agentMarkers
        val old = settings.read()
        val markers = AgentMarkersSettings(
            builtInConventions = !old.builtInConventions,
            patterns = listOf(
                AgentMarkerPattern(name = "Acme Bot", type = "CO_AUTHOR_EMAIL", value = ".*-bot@acme\\.com"),
            ),
        )
        try {
            settings.save(markers)
            assertEquals(markers, settings.read())
        } finally {
            settings.save(old)
        }
    }
}
