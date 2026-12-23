package net.nemerosa.ontrack.it

import tools.jackson.databind.ObjectMapper
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.mockk
import net.nemerosa.ontrack.common.RunProfile
import net.nemerosa.ontrack.it.AbstractITTestSupport.AbstractIntegrationTestConfiguration
import net.nemerosa.ontrack.json.ObjectMapperFactory.create
import net.nemerosa.ontrack.model.structure.NameDescription
import net.nemerosa.ontrack.model.structure.SearchIndexStartupReset
import net.nemerosa.ontrack.test.TestUtils
import org.junit.jupiter.api.BeforeEach
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.*
import org.springframework.core.convert.converter.ConverterRegistry
import org.springframework.core.convert.support.DefaultConversionService
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.annotation.Transactional
import javax.sql.DataSource

@Transactional
@ActiveProfiles(profiles = [RunProfile.DEV])
@SpringBootTest(
    classes = [
        AbstractIntegrationTestConfiguration::class
    ],
    webEnvironment = SpringBootTest.WebEnvironment.NONE
)
@TestPropertySource(
    properties = [
        "spring.rabbitmq.host=localhost",
        "spring.rabbitmq.username=ontrack",
        "spring.rabbitmq.password=ontrack",
        "spring.graphql.schema.locations=classpath:graphql/",
        // The "Simulated gate" workflow node executor, the mock SCM and the mock Jenkins are off by
        // default and are not picked up from application-dev.yml here: these tests boot their own
        // configuration, not the UI application.
        "ontrack.config.extension.workflows.mock.enabled=true",
        "ontrack.config.extension.scm.mock.enabled=true",
        "ontrack.config.extension.jenkins.mock.enabled=true",
        // Nothing to wait for: no other instance runs side by side
        "ontrack.config.search.index.startup-delay=0",
        // The assisted changes and the search renames are processed at once, after the commit which
        // triggers them (#2083). Through the queue, they could be consumed by the integration tests
        // of another module, running at the same time on the same broker, whose mock SCM and search
        // indexers are not the ones of this module.
        "ontrack.extension.queue.specific.assisted-change.async=false",
        "ontrack.extension.queue.specific.search-rename.async=false",
        // The notifications finishing in the background are polled in place, at the end of their
        // processing (#2157): through the queue, their polls could be consumed by the integration
        // tests of another module, running at the same time on the same broker.
        "ontrack.extension.queue.specific[notification.polling].async=false",
    ]
)
abstract class AbstractITTestSupport {

    @Autowired
    protected lateinit var dataSource: DataSource

    @Autowired(required = false)
    private var searchIndexStartupResets: List<SearchIndexStartupReset> = emptyList()

    /**
     * On a fresh stack, the search documents are rebuilt in the background at startup, which would
     * interfere with the documents a test indexes in the meantime.
     */
    @BeforeEach
    fun awaitSearchIndexStartupReset() {
        searchIndexStartupResets.forEach { it.awaitCompletion() }
    }

    /**
     * Named Jdbc template for tests that need direct access to the database
     */
    protected val namedParameterJdbcTemplate: NamedParameterJdbcTemplate
        get() = NamedParameterJdbcTemplate(dataSource!!)

    @Configuration
    @Profile(RunProfile.DEV)
    @ComponentScan("net.nemerosa.ontrack")
    @EnableAutoConfiguration
    class AbstractIntegrationTestConfiguration {

        private val logger: Logger = LoggerFactory.getLogger(AbstractITTestSupport::class.java)

        /**
         * No identity provider in the tests: the JWT decoder is a mock, unless a test gives the
         * resource server a public key to check the tokens with, to run the real decoder of Spring
         * Boot (see `AbstractJwtTypeIT`).
         */
        @Bean
        @ConditionalOnExpression("'\${spring.security.oauth2.resourceserver.jwt.public-key-location:}' == ''")
        fun jwtDecoder(): JwtDecoder = mockk<JwtDecoder>(relaxed = true)

        @Bean
        fun meterRegistry(): MeterRegistry {
            return SimpleMeterRegistry()
        }

        @Bean
        fun converterRegistry(): ConverterRegistry {
            return DefaultConversionService()
        }

        @Bean
        @Primary
        fun dataSourceProperties(): DataSourceProperties {
            // Configuration using system properties
            val dbURL = System.getProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/ontrack")
            val dbUser = System.getProperty("spring.datasource.username", "ontrack")
            val dbPassword = System.getProperty("spring.datasource.password", "ontrack")
            // Logging
            logger.info("[test][jdbc] URL = {}", dbURL)
            // Properties
            val properties = DataSourceProperties()
            properties.driverClassName = "org.postgresql.Driver"
            properties.url = dbURL
            properties.username = dbUser
            properties.password = dbPassword
            return properties
        }
    }

    protected val objectMapper: ObjectMapper = create()

    companion object {
        fun nameDescription(): NameDescription {
            val uid = TestUtils.uid("")
            return NameDescription(
                uid,
                String.format("%s description", uid)
            )
        }
    }
}
