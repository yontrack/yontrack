package net.nemerosa.ontrack.extension.license

import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * The public `compose/docker-compose.yml` must not ship a licence key (#2211): the free edition needs a
 * personal key, requested at https://yontrack.com/free, and Compose refuses to start without one.
 *
 * The `test` task declares the compose file as an input, so that the build cache never skips this test
 * after a change to it.
 */
class ComposeLicenseKeyTest {

    private val composeFile = File(
        System.getProperty("ontrack.test.compose-file") ?: "../compose/docker-compose.yml"
    )

    @Test
    fun `The local Docker Compose has no default licence key`() {
        val text = composeFile.readText()
        assertFalse(
            Regex("""\$\{ONTRACK_CONFIG_LICENSE_KEY:?-""").containsMatchIn(text),
            "$composeFile must not give ONTRACK_CONFIG_LICENSE_KEY a default value"
        )
        val lines = text.lines().filter { it.trim().startsWith("ONTRACK_CONFIG_LICENSE_KEY:") }
        assertEquals(1, lines.size, "$composeFile must set ONTRACK_CONFIG_LICENSE_KEY once")
        assertEquals(
            """ONTRACK_CONFIG_LICENSE_KEY: "${'$'}{ONTRACK_CONFIG_LICENSE_KEY:?Get a free licence key at https://yontrack.com/free}"""",
            lines.single().trim(),
            "$composeFile must require ONTRACK_CONFIG_LICENSE_KEY"
        )
    }

}
