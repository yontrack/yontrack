package net.nemerosa.ontrack.graphql.dashboards

import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.model.dashboards.blocks.BlockService
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchema
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchemaService
import net.nemerosa.ontrack.model.json.schema.JsonSchemaService
import net.nemerosa.ontrack.model.security.Account
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WidgetBlockControllerIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var blockService: BlockService

    @Autowired
    private lateinit var viewSchemaService: ViewSchemaService

    @Autowired
    private lateinit var jsonSchemaService: JsonSchemaService

    private fun user(): Account = asAdmin { doCreateAccount() }

    private fun <T> Account.run(code: () -> T): T = asFixedAccount(this, code)

    private fun JsonNode.strings(): List<String> = values().map { it.asString() }

    @Test
    fun `A block is registered by being a component`() {
        val block = assertNotNull(blockService.findByKey(SampleTestBlock.KEY))
        assertEquals("Sample", block.name)
        assertTrue(blockService.findAll().any { it.key == SampleTestBlock.KEY })
        assertEquals(blockService.findAll().map { it.key }.sorted(), blockService.findAll().map { it.key })
        assertNull(blockService.findByKey("test/Unknown"))
    }

    @Test
    fun `Any user gets the registered blocks with the schema of their options`() {
        user().run {
            val data = run(
                """
                    {
                        widgetBlocks {
                            key
                            name
                            description
                            optionsSchema
                        }
                    }
                """
            )
            val block = data.path("widgetBlocks").single { it.path("key").asString() == SampleTestBlock.KEY }
            assertEquals("Sample", block.path("name").asString())
            assertEquals("Sample block, for the tests only", block.path("description").asString())
            val optionsSchema = block.path("optionsSchema")
            assertEquals("object", optionsSchema.path("type").asString())
            assertEquals(
                listOf("title", "value", "content"),
                optionsSchema.path("properties").propertyNames().toList()
            )
            assertEquals(listOf("value"), optionsSchema.path("required").strings())
            assertEquals(
                "#/\$defs/blocks",
                optionsSchema.path("properties").path("content").path("\$ref").asString()
            )
        }
    }

    @Test
    fun `Any user gets the schema of the views, aggregated from the registered blocks`() {
        user().run {
            val data = run("""{ widgetViewSchema }""")
            val schema = data.path("widgetViewSchema")
            assertEquals("https://json-schema.org/draft/2020-12/schema", schema.path("\$schema").asString())
            assertTrue(schema.path("\$id").asString().endsWith("/widget-view"), "ID of the schema")
            assertEquals(1, schema.path("properties").path("version").path("const").asInt())
            // The test block is part of it
            assertTrue(
                SampleTestBlock.KEY in schema.path("\$defs").path("block").path("properties").path("type")
                    .path("enum").strings(),
                "The test block is a possible type of block"
            )
            val block = schema.path("\$defs").path(ViewSchema.blockDef(SampleTestBlock.KEY))
            assertEquals("Sample", block.path("title").asString())
            assertEquals(
                listOf("title", "value", "content"),
                block.path("properties").path("options").path("properties").propertyNames().toList()
            )
            // It is the schema of the service
            assertEquals(viewSchemaService.getViewSchema(), schema)
        }
    }

    @Test
    fun `The schema of the views is listed on the Resources page and can be downloaded`() {
        user().run {
            val data = run(
                """
                    {
                        jsonSchemaDefinitions {
                            key
                            id
                            title
                            description
                        }
                    }
                """
            )
            val definition = data.path("jsonSchemaDefinitions").single { it.path("key").asString() == "widget-view" }
            assertEquals("Widget view", definition.path("title").asString())
            assertTrue(definition.path("id").asString().endsWith("/widget-view"), "ID of the schema")
            assertTrue(definition.path("description").asString().isNotBlank(), "Description of the schema")
            // What the Resources page downloads
            val downloaded = jsonSchemaService.getJsonSchema("widget-view")
            assertEquals(definition.path("id").asString(), downloaded.path("\$id").asString())
            assertEquals(viewSchemaService.getViewSchema(), downloaded)
        }
    }
}
