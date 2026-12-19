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
    fun `The first blocks are registered, with the options they declare`() {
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
            val blocks = data.path("widgetBlocks").associateBy { it.path("key").asString() }
            // Other blocks may be registered: the test one, the ones of the extensions
            mapOf(
                "Stat" to listOf("title", "value", "unit", "link"),
                "Text" to listOf("content"),
                "List" to listOf("items", "content"),
                "Table" to listOf("rows", "columns"),
                "EntityLink" to listOf("kind", "entity", "text"),
            ).forEach { (key, options) ->
                val block = assertNotNull(blocks[key], "The block $key is registered")
                assertTrue(block.path("name").asString().isNotBlank(), "Name of $key")
                assertTrue(block.path("description").asString().isNotBlank(), "Description of $key")
                assertEquals(
                    options,
                    block.path("optionsSchema").path("properties").propertyNames().toList(),
                    "Options of $key"
                )
            }
        }
    }

    @Test
    fun `The chart blocks are registered, with the options they declare`() {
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
            val blocks = data.path("widgetBlocks").associateBy { it.path("key").asString() }
            mapOf(
                "ChartLine" to listOf("data", "category", "series", "height"),
                "ChartBar" to listOf("data", "category", "series", "height"),
                "ChartPie" to listOf("data", "name", "value", "height"),
            ).forEach { (key, options) ->
                val block = assertNotNull(blocks[key], "The block $key is registered")
                assertTrue(block.path("name").asString().isNotBlank(), "Name of $key")
                assertTrue(block.path("description").asString().isNotBlank(), "Description of $key")
                assertEquals(
                    options,
                    block.path("optionsSchema").path("properties").propertyNames().toList(),
                    "Options of $key"
                )
            }
        }
    }

    /**
     * Validates a view of charts over the branches of the projects.
     */
    private fun chartsValidation(vararg blocks: Map<String, Any>): JsonNode =
        run(
            """
                query(${'$'}view: JSON) {
                    widgetDefinitionValidation(input: {
                        name: "Branches",
                        query: "{ projects { id name branches { id name } } }",
                        view: ${'$'}view
                    }) {
                        valid
                        problems {
                            location
                            code
                            message
                        }
                    }
                }
            """,
            mapOf("view" to mapOf("version" to 1, "blocks" to blocks.toList()))
        ).path("widgetDefinitionValidation")

    @Test
    fun `A view made of the chart blocks is a valid content`() {
        user().run {
            val cartesian = mapOf(
                "data" to mapOf("\$path" to "/projects"),
                "category" to "/name",
                "series" to listOf(
                    mapOf("field" to "/id", "label" to "ID"),
                    mapOf("field" to "/branches/0/id", "label" to mapOf("\$path" to "/projects/0/name")),
                ),
                "height" to 320,
            )
            val validation = chartsValidation(
                mapOf("type" to "ChartLine", "options" to cartesian),
                mapOf("type" to "ChartBar", "options" to cartesian),
                mapOf(
                    "type" to "ChartPie",
                    "options" to mapOf(
                        "data" to mapOf(
                            "\$path" to "/projects/0/branches",
                            "transforms" to listOf(mapOf("type" to "group-by", "by" to "/name")),
                        ),
                        "name" to "/key",
                        "value" to "/items/0/id",
                    ),
                ),
            )
            assertEquals(emptyList(), validation.path("problems").toList(), "No problem")
            assertTrue(validation.path("valid").asBoolean(), "Valid content")
        }
    }

    @Test
    fun `The fields of a chart are pointers, and a chart needs a series`() {
        user().run {
            val validation = chartsValidation(
                mapOf(
                    "type" to "ChartBar",
                    "options" to mapOf(
                        "data" to mapOf("\$path" to "/projects"),
                        "category" to "name",
                        "series" to emptyList<Any>(),
                    ),
                ),
                mapOf(
                    "type" to "ChartPie",
                    "options" to mapOf(
                        "data" to mapOf("\$path" to "/projects"),
                        "name" to "/name",
                        "value" to "id",
                    ),
                ),
            )
            assertEquals(false, validation.path("valid").asBoolean(), "Invalid content")
            assertEquals(
                listOf(
                    "/view/blocks/0/options/category" to "VIEW_POINTER",
                    "/view/blocks/0/options/series" to "VIEW_INVALID",
                    "/view/blocks/1/options/value" to "VIEW_POINTER",
                ),
                validation.path("problems").values()
                    .map { it.path("location").asString() to it.path("code").asString() }
            )
        }
    }

    @Test
    fun `A view made of the first blocks is a valid content`() {
        user().run {
            val data = run(
                """
                    query(${'$'}view: JSON) {
                        widgetDefinitionValidation(input: {
                            name: "Projects",
                            query: "{ projects { id name branches { id name } } }",
                            view: ${'$'}view
                        }) {
                            valid
                            problems {
                                location
                                code
                                message
                            }
                        }
                    }
                """,
                mapOf(
                    "view" to mapOf(
                        "version" to 1,
                        "blocks" to listOf(
                            mapOf(
                                "type" to "Stat",
                                "options" to mapOf(
                                    "title" to "Projects",
                                    "value" to mapOf(
                                        "\$path" to "/projects",
                                        "transforms" to listOf(mapOf("type" to "count")),
                                    ),
                                ),
                            ),
                            mapOf(
                                "type" to "Text",
                                "options" to mapOf(
                                    "content" to listOf("First project: ", mapOf("\$path" to "/projects/0/name")),
                                ),
                            ),
                            mapOf(
                                "type" to "Table",
                                "options" to mapOf(
                                    "rows" to mapOf("\$path" to "/projects"),
                                    "columns" to listOf(
                                        mapOf(
                                            "title" to "Project",
                                            "cell" to mapOf(
                                                "type" to "EntityLink",
                                                "options" to mapOf(
                                                    "kind" to "PROJECT",
                                                    "entity" to mapOf("\$item" to ""),
                                                ),
                                            ),
                                        ),
                                        mapOf(
                                            "title" to "Branches",
                                            "cell" to mapOf(
                                                "type" to "List",
                                                "options" to mapOf(
                                                    "items" to mapOf("\$item" to "/branches"),
                                                    "content" to listOf(
                                                        mapOf(
                                                            "type" to "EntityLink",
                                                            "options" to mapOf(
                                                                "kind" to "BRANCH",
                                                                "entity" to mapOf("\$item" to ""),
                                                            ),
                                                        ),
                                                    ),
                                                ),
                                            ),
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    ),
                )
            )
            val validation = data.path("widgetDefinitionValidation")
            assertEquals(emptyList(), validation.path("problems").toList(), "No problem")
            assertTrue(validation.path("valid").asBoolean(), "Valid content")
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
