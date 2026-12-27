package net.nemerosa.ontrack.build

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KdslStackTest {

    @Test
    fun `slot zero reproduces the historical ports`() {
        // These are the defaults baked into ACCProperties and into the three
        // compose files, and what every CI runner gets.
        val instance = KdslStackInstance(slug = "yontrack", slot = 0)
        assertEquals(8080, instance.ontrackPort)
        assertEquals(8800, instance.ontrackManagementPort)
        assertEquals(8086, instance.influxdbPort)
        assertEquals(3000, instance.uiPort)
        assertEquals(8008, instance.keycloakPort)
        assertEquals(19000, instance.minioPort)
        assertEquals("http://localhost:8080", instance.ontrackUrl)
        assertEquals("http://localhost:8800/manage", instance.ontrackManagementUrl)
        assertEquals("http://localhost:8086", instance.influxdbUrl)
    }

    @Test
    fun `instance derives every port from its slot`() {
        val instance = KdslStackInstance(slug = "feature-a", slot = 2)
        assertEquals("yontrack-kdsl-feature-a", instance.projectName)
        assertEquals("yontrack-kdsl-ldap-feature-a", instance.ldapProjectName)
        assertEquals("yontrack-kdsl-oidc-feature-a", instance.oidcProjectName)
        assertEquals(3200, instance.uiPort)
        assertEquals(589, instance.ldapPort)
        assertEquals(836, instance.ldapsPort)
        assertEquals(5632, instance.postgresPort)
        assertEquals(5872, instance.rabbitPort)
        assertEquals(15872, instance.rabbitManagementPort)
        assertEquals(8208, instance.keycloakPort)
        assertEquals(8280, instance.ontrackPort)
        assertEquals(8286, instance.influxdbPort)
        assertEquals(9000, instance.ontrackManagementPort)
        assertEquals(6500, instance.jacocoPort)
        assertEquals(19200, instance.minioPort)
        assertEquals("http://localhost:19200", instance.minioUrl)
        assertEquals("http://localhost:9000/manage", instance.ontrackManagementUrl)
    }

    @Test
    fun `the JaCoCo agent port is offset per slot like every other port`() {
        // The coverage override publishes the agent's tcpserver (#1819). A port in a compose file
        // and not here is not wired, and a hardcoded 6300 would make two checkouts collide.
        assertEquals(6300, KdslStackInstance(slug = "yontrack", slot = 0).jacocoPort)
        assertEquals(6400, KdslStackInstance(slug = "feature-a", slot = 1).jacocoPort)
        assertEquals(6600, KdslStackInstance(slug = "feature-a", slot = 3).jacocoPort)
        assertTrue(KdslStack.BASE_JACOCO in KdslStack.BASE_PORTS, "the agent port must be probed too")
    }

    @Test
    fun `Elasticsearch is not part of the acceptance stacks`() {
        // Search runs in Postgres (ADR 0017), and Elasticsearch left the acceptance stacks with
        // #1883: its port is neither published nor probed, so it cannot refuse a slot.
        assertFalse(9200 in KdslStack.BASE_PORTS, "Elasticsearch's 9200 must not be probed")
        val instance = KdslStackInstance(slug = "feature-a", slot = 1)
        assertTrue(
            instance.composeEnvironment.keys.none { it.contains("ELASTIC") },
            "no compose variable for Elasticsearch: ${instance.composeEnvironment.keys}",
        )
    }

    @Test
    fun `no two base ports collide over the slot range`() {
        // 6300 sits between RabbitMQ's 5672 and Keycloak's 8008, and the slots offset by 100 each:
        // adding a port is only safe as long as no slot of one lands on another slot of another.
        val all = (0..KdslStack.SLOT_MAX).flatMap { StackSlots.ports(KdslStack.BASE_PORTS, it) }
        assertEquals(all.size, all.toSet().size, "two ports of the same or different slots collide")
    }

    @Test
    fun `the compose project names need no slot`() {
        // Naming the three Compose projects is what the Compose extension is
        // configured with, and configuration must claim no slot and probe no
        // port -- so the names come from the checkout path alone.
        val names = KdslStack.names(File("/home/dev/feature-a"))
        assertEquals("feature-a", names.slug)
        assertEquals("yontrack-kdsl-feature-a", names.projectName)
        assertEquals("yontrack-kdsl-ldap-feature-a", names.ldapProjectName)
        assertEquals("yontrack-kdsl-oidc-feature-a", names.oidcProjectName)
        assertEquals("yontrack-kdsl-ha-feature-a", names.haProjectName)
        assertEquals("yontrack-kdsl-kubernetes-feature-a", names.kubernetesProjectName)
    }

    @Test
    fun `a resolved instance carries the same project names`() {
        // The extension is configured from the names and the stack is brought
        // up under the instance's project, so the two must not drift apart.
        val names = KdslStack.names(File("/home/dev/feature-a"))
        val instance = KdslStackInstance(slug = names.slug, slot = 2)
        assertEquals(names.projectName, instance.projectName)
        assertEquals(names.ldapProjectName, instance.ldapProjectName)
        assertEquals(names.oidcProjectName, instance.oidcProjectName)
        assertEquals(names.haProjectName, instance.haProjectName)
        assertEquals(names.kubernetesProjectName, instance.kubernetesProjectName)
    }

    @Test
    fun `the five variants get five different compose projects`() {
        val instance = KdslStackInstance(slug = "feature-a", slot = 1)
        val projects = setOf(
            instance.projectName,
            instance.ldapProjectName,
            instance.oidcProjectName,
            instance.haProjectName,
            instance.kubernetesProjectName,
        )
        assertEquals(5, projects.size, "the five variants must not share a Compose project")
    }

    @Test
    fun `slot zero gives the two backends of the HA stack their base ports`() {
        // The proxy takes the slot's Ontrack port, so that `connection.url` means the same thing in
        // both suites; each backend gets an app and a management port of its own (#2076).
        val instance = KdslStackInstance(slug = "yontrack", slot = 0)
        assertEquals(18080, instance.haAPort)
        assertEquals(18880, instance.haAManagementPort)
        assertEquals(18081, instance.haBPort)
        assertEquals(18881, instance.haBManagementPort)
        assertEquals("http://localhost:18080", instance.haAUrl)
        assertEquals("http://localhost:18880/manage", instance.haAManagementUrl)
        assertEquals("http://localhost:18081", instance.haBUrl)
        assertEquals("http://localhost:18881/manage", instance.haBManagementUrl)
    }

    @Test
    fun `the ports of the two backends are offset per slot and probed`() {
        val instance = KdslStackInstance(slug = "feature-a", slot = 2)
        assertEquals(18280, instance.haAPort)
        assertEquals(19080, instance.haAManagementPort)
        assertEquals(18281, instance.haBPort)
        assertEquals(19081, instance.haBManagementPort)
        listOf(
            KdslStack.BASE_HA_A,
            KdslStack.BASE_HA_A_MGMT,
            KdslStack.BASE_HA_B,
            KdslStack.BASE_HA_B_MGMT,
        ).forEach { base ->
            assertTrue(base in KdslStack.BASE_PORTS, "the HA port $base must be probed too")
        }
    }

    @Test
    fun `the HA tests are pointed at the proxy and at each backend`() {
        val instance = KdslStackInstance(slug = "feature-a", slot = 2)
        assertEquals(
            mapOf(
                // Through the proxy, on the slot's Ontrack port
                "ontrack.acceptance.connection.url" to "http://localhost:8280",
                // The token comes from A's management endpoint: the proxy publishes none
                "ontrack.acceptance.connection.mgt.url" to "http://localhost:19080/manage",
                "ontrack.acceptance.ha.a.url" to "http://localhost:18280",
                "ontrack.acceptance.ha.a.mgt.url" to "http://localhost:19080/manage",
                "ontrack.acceptance.ha.b.url" to "http://localhost:18281",
                "ontrack.acceptance.ha.b.mgt.url" to "http://localhost:19081/manage",
                // The containers of the stack, which a test kills and starts again
                "ontrack.acceptance.ha.project" to "yontrack-kdsl-ha-feature-a",
            ),
            instance.haSystemProperties,
        )
    }

    @Test
    fun `slot zero gives the Kubernetes stack its base ports`() {
        val instance = KdslStackInstance(slug = "yontrack", slot = 0)
        assertEquals(16443, instance.kubernetesApiPort)
        assertEquals(17080, instance.kubernetesGitPort)
        assertEquals("https://localhost:16443", instance.kubernetesApiUrl)
        assertEquals("http://localhost:17080", instance.kubernetesGitUrl)
    }

    @Test
    fun `the Kubernetes ports are offset per slot, probed and passed to compose`() {
        val instance = KdslStackInstance(slug = "feature-a", slot = 2)
        assertEquals(16643, instance.kubernetesApiPort)
        assertEquals(17280, instance.kubernetesGitPort)
        assertEquals("yontrack-kdsl-kubernetes-feature-a", instance.kubernetesProjectName)
        assertTrue(KdslStack.BASE_KUBERNETES_API in KdslStack.BASE_PORTS, "the API port must be probed too")
        assertTrue(KdslStack.BASE_KUBERNETES_GIT in KdslStack.BASE_PORTS, "the Git port must be probed too")
        assertEquals("16643", instance.composeEnvironment["YONTRACK_KDSL_KUBERNETES_API_PORT"])
        assertEquals("17280", instance.composeEnvironment["YONTRACK_KDSL_KUBERNETES_GIT_PORT"])
    }

    @Test
    fun `the Kubernetes tests are pointed at the single backend and the Git server`() {
        val instance = KdslStackInstance(slug = "feature-a", slot = 2)
        assertEquals(
            mapOf(
                "ontrack.acceptance.connection.url" to "http://localhost:8280",
                "ontrack.acceptance.connection.mgt.url" to "http://localhost:9000/manage",
                "ontrack.acceptance.kubernetes.git.url" to "http://localhost:17280",
            ),
            instance.kubernetesSystemProperties,
        )
    }

    @Test
    fun `the main suite is not given the HA properties`() {
        val instance = KdslStackInstance(slug = "feature-a", slot = 2)
        assertTrue(
            instance.systemProperties.keys.none { it.startsWith("ontrack.acceptance.ha.") },
            "the main suite runs against one backend: ${instance.systemProperties.keys}",
        )
    }

    @Test
    fun `the tests are pointed at every port they reach`() {
        val instance = KdslStackInstance(slug = "feature-a", slot = 2)
        val properties = instance.systemProperties.values.joinToString(" ")
        listOf(
            instance.ontrackPort,
            instance.ontrackManagementPort,
            instance.influxdbPort,
            instance.keycloakPort,
        ).forEach { port ->
            assertTrue(properties.contains(port.toString()), "no property points at port $port")
        }
    }

    @Test
    fun `the Playwright suite is pointed at the slot of the stack`() {
        // Without these, connection.js falls back to the slot-0 ports and every test of a linked
        // worktree fails in its fixture, getting a token from the wrong stack (#1847).
        val instance = KdslStackInstance(slug = "feature-a", slot = 2)
        assertEquals(
            mapOf(
                // The management root: the fixture appends /manage itself.
                "ONTRACK_MGT_URL" to "http://localhost:9000",
                "ONTRACK_UI_URL" to "http://localhost:3200",
                "ONTRACK_BACKEND_URL" to "http://localhost:8280",
            ),
            instance.playwrightEnvironment,
        )
    }

    @Test
    fun `slot zero gives Playwright its historical defaults`() {
        // The defaults of ontrack-web-tests/ontrack/connection.js.
        assertEquals(
            mapOf(
                "ONTRACK_MGT_URL" to "http://localhost:8800",
                "ONTRACK_UI_URL" to "http://localhost:3000",
                "ONTRACK_BACKEND_URL" to "http://localhost:8080",
            ),
            KdslStackInstance(slug = "yontrack", slot = 0).playwrightEnvironment,
        )
    }

    @Test
    fun `the internal url is never offset`() {
        // ontrack.acceptance.connection.internal.url is how Yontrack reaches
        // itself from inside its own container, where 8080 is always right
        // and the host port means nothing.
        val instance = KdslStackInstance(slug = "feature-a", slot = 2)
        assertFalse(
            instance.systemProperties.containsKey("ontrack.acceptance.connection.internal.url"),
            "the internal URL must be left at its container-local default",
        )
    }

    @Test
    fun `the compose environment covers every base port`() {
        val instance = KdslStackInstance(slug = "feature-a", slot = 2)
        assertEquals(
            KdslStack.BASE_PORTS.size,
            instance.composeEnvironment.size,
            "one compose variable per base port",
        )
    }

    @Test
    fun `the recorded instance can be read back`() {
        val dir = java.nio.file.Files.createTempDirectory("kdsl-stack-test").toFile()
        try {
            val file = File(dir, "instance.env")
            KdslStackInstance(slug = "feature-a", slot = 3).writeInstanceEnv(file)
            assertEquals(3, StackSlots.readRecordedSlot(file, KdslStack.SLOT_KEY))
            val text = file.readText()
            assertTrue(text.contains("YONTRACK_KDSL_ONTRACK_PORT=8380"), text)
            assertTrue(text.contains("YONTRACK_KDSL_JACOCO_PORT=6600"), text)
            assertTrue(text.contains("YONTRACK_KDSL_MINIO_PORT=19300"), text)
            assertTrue(text.contains("YONTRACK_KDSL_MINIO_URL=http://localhost:19300"), text)
            assertTrue(text.contains("KDSL_OIDC_PROJECT=yontrack-kdsl-oidc-feature-a"), text)
            assertTrue(text.contains("KDSL_HA_PROJECT=yontrack-kdsl-ha-feature-a"), text)
            assertTrue(text.contains("YONTRACK_KDSL_HA_A_PORT=18380"), text)
            assertTrue(text.contains("YONTRACK_KDSL_HA_B_MGMT_PORT=19181"), text)
            assertTrue(text.contains("YONTRACK_KDSL_HA_A_URL=http://localhost:18380"), text)
            assertTrue(text.contains("YONTRACK_KDSL_HA_B_URL=http://localhost:18381"), text)
            assertTrue(text.contains("KDSL_KUBERNETES_PROJECT=yontrack-kdsl-kubernetes-feature-a"), text)
            assertTrue(text.contains("YONTRACK_KDSL_KUBERNETES_API_PORT=16743"), text)
            assertTrue(text.contains("YONTRACK_KDSL_KUBERNETES_GIT_PORT=17380"), text)
            assertTrue(text.contains("YONTRACK_KDSL_KUBERNETES_API_URL=https://localhost:16743"), text)
            assertTrue(text.contains("YONTRACK_KDSL_KUBERNETES_GIT_URL=http://localhost:17380"), text)
            assertTrue(text.contains("ontrack.acceptance.kubernetes.git.url=http://localhost:17380"), text)
        } finally {
            dir.deleteRecursively()
        }
    }
}
