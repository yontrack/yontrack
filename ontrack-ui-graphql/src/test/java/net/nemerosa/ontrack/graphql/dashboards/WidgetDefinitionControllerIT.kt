package net.nemerosa.ontrack.graphql.dashboards

import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.getRequiredTextField
import net.nemerosa.ontrack.model.dashboards.*
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WidgetDefinitionControllerIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var widgetDefinitionService: WidgetDefinitionService

    private fun user(): Account = asAdmin { doCreateAccount() }

    private fun <T> Account.run(code: () -> T): T = asFixedAccount(this, code)

    /**
     * @param view Value of the `view` variable the [input] may use: a view with bindings is not
     * written as a GraphQL literal, where a path keyword is no name
     */
    private fun mutation(name: String, input: String, view: Any? = null): JsonNode {
        val declaration = if (view != null) "(${'$'}view: JSON)" else ""
        val data = run(
            """
                mutation$declaration {
                    $name(input: $input) {
                        errors {
                            message
                            exception
                        }
                        problems {
                            location
                            code
                            message
                            line
                            column
                        }
                        widgetDefinition {
                            id
                            name
                            scope
                            state
                            draftOf
                        }
                    }
                }
            """,
            if (view != null) mapOf("view" to view) else emptyMap(),
        )
        return data.path(name)
    }

    private fun definition(name: String, input: String, view: Any? = null): JsonNode {
        val payload = mutation(name, input, view)
        assertTrue(payload.path("errors").isNull || payload.path("errors").isEmpty, "No error: $payload")
        return payload.path("widgetDefinition")
    }

    private fun createDraft(name: String = uid("wd_")): String =
        definition("createWidgetDefinitionDraft", """{name: "$name"}""").getRequiredTextField("id")

    /**
     * A draft whose content can be published.
     */
    private fun createPublishableDraft(name: String = uid("wd_")): String =
        definition("createWidgetDefinitionDraft", """{name: "$name", $PUBLISHABLE}""").getRequiredTextField("id")

    private fun createPublished(name: String = uid("wd_")): String =
        createPublishableDraft(name).also { definition("publishWidgetDefinition", """{id: "$it"}""") }

    @Test
    fun `Creating a draft with all its content and getting it back`() {
        val name = uid("wd_")
        user().run {
            val data = run(
                """
                    mutation {
                        createWidgetDefinitionDraft(input: {
                            name: "$name",
                            description: "Promotions of a branch",
                            query: "query(${'$'}p: String!) { projects(name: ${'$'}p) { name } }",
                            variables: [
                                {
                                    name: "branch",
                                    label: "Branch",
                                    type: BRANCH,
                                    required: true,
                                    default: { project: "yontrack", branch: "main" },
                                    targets: { project: "p", branch: "b" }
                                },
                                {
                                    name: "period",
                                    label: "Period",
                                    type: CHOICE,
                                    default: "week",
                                    choices: ["day", "week"]
                                }
                            ],
                            view: { blocks: [ { type: "stat" } ] }
                        }) {
                            errors {
                                message
                            }
                            widgetDefinition {
                                id
                            }
                        }
                    }
                """
            )
            val id = data.path("createWidgetDefinitionDraft").path("widgetDefinition").getRequiredTextField("id")
            run(
                """
                    {
                        widgetDefinition(id: "$id") {
                            id
                            name
                            description
                            scope
                            state
                            query
                            variables {
                                name
                                label
                                type
                                required
                                default
                                choices
                                targets {
                                    project
                                    branch
                                    name
                                }
                            }
                            view
                            draftOf
                            draft {
                                id
                            }
                            authorizations {
                                edit
                                share
                                delete
                            }
                        }
                    }
                """
            ) { result ->
                assertEquals(
                    mapOf(
                        "id" to id,
                        "name" to name,
                        "description" to "Promotions of a branch",
                        "scope" to "PRIVATE",
                        "state" to "DRAFT",
                        "query" to "query(\$p: String!) { projects(name: \$p) { name } }",
                        "variables" to listOf(
                            mapOf(
                                "name" to "branch",
                                "label" to "Branch",
                                "type" to "BRANCH",
                                "required" to true,
                                "default" to mapOf("project" to "yontrack", "branch" to "main"),
                                "choices" to null,
                                "targets" to mapOf("project" to "p", "branch" to "b", "name" to null),
                            ),
                            mapOf(
                                "name" to "period",
                                "label" to "Period",
                                "type" to "CHOICE",
                                "required" to false,
                                "default" to "week",
                                "choices" to listOf("day", "week"),
                                "targets" to null,
                            ),
                        ),
                        "view" to mapOf("blocks" to listOf(mapOf("type" to "stat"))),
                        "draftOf" to null,
                        "draft" to null,
                        "authorizations" to mapOf("edit" to true, "share" to false, "delete" to true),
                    ).asJson(),
                    result.path("widgetDefinition")
                )
            }
        }
    }

    @Test
    fun `A draft needs nothing but a name`() {
        user().run {
            val id = createDraft()
            run(
                """
                    {
                        widgetDefinition(id: "$id") {
                            description
                            query
                            variables {
                                name
                            }
                            view
                        }
                    }
                """
            ) { result ->
                assertEquals(
                    mapOf(
                        "description" to "",
                        "query" to "",
                        "variables" to emptyList<String>(),
                        "view" to null,
                    ).asJson(),
                    result.path("widgetDefinition")
                )
            }
        }
    }

    @Test
    fun `Saving a draft overwrites it`() {
        user().run {
            val id = createDraft()
            val saved = definition(
                "saveWidgetDefinitionDraft",
                """{id: "$id", name: "Renamed", query: "{ projects { name } }", view: [1, 2]}"""
            )
            assertEquals("Renamed", saved.getRequiredTextField("name"))
            assertEquals("DRAFT", saved.getRequiredTextField("state"))
            val stored = widgetDefinitionService.getDefinition(id)
            assertEquals("{ projects { name } }", stored.query)
            assertEquals(listOf(1, 2).asJson(), stored.view)
        }
    }

    @Test
    fun `Publishing, opening a draft beside the definition and publishing it in its place`() {
        user().run {
            val id = createPublishableDraft()
            val published = definition("publishWidgetDefinition", """{id: "$id"}""")
            assertEquals(id, published.getRequiredTextField("id"))
            assertEquals("PUBLISHED", published.getRequiredTextField("state"))
            assertEquals("PRIVATE", published.getRequiredTextField("scope"))

            val draft = definition("openWidgetDefinitionDraft", """{id: "$id"}""")
            val draftId = draft.getRequiredTextField("id")
            assertEquals("DRAFT", draft.getRequiredTextField("state"))
            assertEquals(id, draft.getRequiredTextField("draftOf"))

            // The published definition gives the draft opened on it
            run(
                """
                    {
                        widgetDefinition(id: "$id") {
                            state
                            draft {
                                id
                            }
                        }
                    }
                """
            ) { result ->
                assertEquals(
                    mapOf("state" to "PUBLISHED", "draft" to mapOf("id" to draftId)).asJson(),
                    result.path("widgetDefinition")
                )
            }

            val name = uid("renamed_")
            definition("saveWidgetDefinitionDraft", """{id: "$draftId", name: "$name", $PUBLISHABLE}""")
            val replaced = definition("publishWidgetDefinition", """{id: "$draftId"}""")
            assertEquals(id, replaced.getRequiredTextField("id"))
            assertEquals(name, replaced.getRequiredTextField("name"))
            assertEquals("PUBLISHED", replaced.getRequiredTextField("state"))

            assertNull(widgetDefinitionService.findDefinition(draftId), "The draft is gone")
        }
    }

    @Test
    fun `Sharing a definition`() {
        val author = user()
        val id = author.run {
            val id = createPublished()
            val shared = definition("shareWidgetDefinition", """{id: "$id"}""")
            assertEquals("SHARED", shared.getRequiredTextField("scope"))
            id
        }
        user().run {
            run(
                """
                    {
                        widgetDefinition(id: "$id") {
                            scope
                            authorizations {
                                edit
                                share
                                delete
                            }
                        }
                    }
                """
            ) { result ->
                assertEquals(
                    mapOf(
                        "scope" to "SHARED",
                        "authorizations" to mapOf("edit" to true, "share" to false, "delete" to false),
                    ).asJson(),
                    result.path("widgetDefinition")
                )
            }
        }
    }

    @Test
    fun `A shared definition names its owner to everybody, without any right on the accounts`() {
        val author = user()
        val id = author.run {
            createPublished().also { definition("shareWidgetDefinition", """{id: "$it"}""") }
        }
        user().run {
            run(
                """
                    {
                        widgetDefinition(id: "$id") {
                            owner {
                                id
                                fullName
                            }
                        }
                    }
                """
            ) { result ->
                assertEquals(
                    mapOf("owner" to mapOf("id" to author.id(), "fullName" to author.fullName)).asJson(),
                    result.path("widgetDefinition")
                )
            }
        }
    }

    @Test
    fun `A definition whose owner was deleted has no owner`() {
        val author = user()
        val id = author.run {
            createPublished().also { definition("shareWidgetDefinition", """{id: "$it"}""") }
        }
        asAdmin { accountService.deleteAccount(author.id) }
        user().run {
            run("""{ widgetDefinition(id: "$id") { name owner { fullName } } }""") { result ->
                assertTrue(result.path("widgetDefinition").path("owner").isNull, "No owner")
            }
        }
    }

    @Test
    fun `Listing the definitions with a filter on the state and the scope`() {
        val author = user()
        val otherShared = user().run {
            createPublished().also { definition("shareWidgetDefinition", """{id: "$it"}""") }
        }
        val otherPrivate = user().run { createPublished() }
        author.run {
            val draft = createDraft()
            val private = createPublished()

            fun ids(arguments: String): List<String> =
                run("""{ widgetDefinitions$arguments { id } }""")
                    .path("widgetDefinitions").values().map { it.getRequiredTextField("id") }

            val all = ids("")
            assertTrue(all.containsAll(listOf(draft, private, otherShared)))
            assertFalse(otherPrivate in all)

            val published = ids("(state: PUBLISHED)")
            assertTrue(published.containsAll(listOf(private, otherShared)))
            assertFalse(draft in published)

            assertEquals(listOf(draft), ids("(state: DRAFT)"))
            assertEquals(listOf(private), ids("(state: PUBLISHED, scope: PRIVATE)"))

            val shared = ids("(scope: SHARED)")
            assertTrue(otherShared in shared)
            assertFalse(private in shared)
        }
    }

    @Test
    fun `The definition of somebody else is not found`() {
        val id = user().run { createDraft() }
        user().run {
            run("""{ widgetDefinition(id: "$id") { id } }""") { result ->
                assertTrue(result.path("widgetDefinition").isNull)
            }
            val payload = mutation("publishWidgetDefinition", """{id: "$id"}""")
            assertEquals(
                "Widget definition not found: $id",
                payload.path("errors").first().getRequiredTextField("message")
            )
        }
    }

    @Test
    fun `A name already used is reported as a user error`() {
        val name = uid("wd_")
        user().run {
            createPublished(name)
            val draft = createPublishableDraft(name)
            val payload = mutation("publishWidgetDefinition", """{id: "$draft"}""")
            assertEquals(
                "Widget definition with the same name already exists: $name",
                payload.path("errors").first().getRequiredTextField("message")
            )
            assertTrue(payload.path("widgetDefinition").isNull)
        }
    }

    @Test
    fun `Deleting a definition`() {
        user().run {
            val id = createPublished()
            run(
                """
                    mutation {
                        deleteWidgetDefinition(input: {id: "$id"}) {
                            errors {
                                message
                            }
                        }
                    }
                """
            ) { data ->
                assertNoUserError(data, "deleteWidgetDefinition")
            }
            assertNull(widgetDefinitionService.findDefinition(id))
        }
    }

    @Test
    fun `An administrator deletes the shared definition of somebody else`() {
        val id = user().run {
            createPublished().also { definition("shareWidgetDefinition", """{id: "$it"}""") }
        }
        asAccountWithGlobalRole(Roles.GLOBAL_ADMINISTRATOR) {
            assertNotNull(widgetDefinitionService.findDefinition(id))
            run(
                """
                    mutation {
                        deleteWidgetDefinition(input: {id: "$id"}) {
                            errors {
                                message
                            }
                        }
                    }
                """
            ) { data ->
                assertNoUserError(data, "deleteWidgetDefinition")
            }
            assertNull(widgetDefinitionService.findDefinition(id))
        }
    }

    /**
     * Saves a private dashboard with one configurable widget, as the current user.
     *
     * @return UUID of the dashboard
     */
    private fun saveDashboardWith(definitionId: String): String =
        run(
            """
                mutation {
                    saveDashboard(input: {
                        name: "${uid("dash_")}",
                        userScope: PRIVATE,
                        widgets: [{
                            key: "home/Configurable",
                            config: {definition: "$definitionId", variables: {}},
                            layout: {x: 0, y: 0, w: 12, h: 20}
                        }],
                        select: false,
                    }) {
                        errors {
                            message
                        }
                        dashboard {
                            uuid
                        }
                    }
                }
            """
        ).let { data ->
            assertNoUserError(data, "saveDashboard")
            data.path("saveDashboard").path("dashboard").getRequiredTextField("uuid")
        }

    @Test
    fun `Deleting a definition in use is refused with the number of dashboards as a user error`() {
        val owner = user()
        val id = owner.run {
            createPublished("In use").also { definition("shareWidgetDefinition", """{id: "$it"}""") }
        }
        // On the private dashboards of two other users
        repeat(2) {
            user().run { saveDashboardWith(id) }
        }
        owner.run {
            run(
                """
                    mutation {
                        deleteWidgetDefinition(input: {id: "$id"}) {
                            errors {
                                message
                                exception
                            }
                        }
                    }
                """
            ) { data ->
                assertEquals(
                    listOf(
                        mapOf(
                            "message" to "The widget definition \"In use\" cannot be deleted: it is used by 2 dashboards.",
                            "exception" to WidgetDefinitionInUseException::class.java.name,
                        )
                    ).asJson(),
                    data.path("deleteWidgetDefinition").path("errors")
                )
            }
            assertNotNull(widgetDefinitionService.findDefinition(id))
        }
    }

    @Test
    fun `A dashboard gives its private definitions and is shared together with them`() {
        user().run {
            val name = uid("wd_")
            val id = createPublished(name)
            val uuid = saveDashboardWith(id)
            // The dashboard tells what sharing it would share
            run(
                """
                    {
                        userDashboards {
                            uuid
                            privateWidgetDefinitions {
                                id
                                name
                            }
                        }
                    }
                """
            ) { data ->
                assertEquals(
                    listOf(mapOf("id" to id, "name" to name)).asJson(),
                    data.path("userDashboards").values().single { it.getRequiredTextField("uuid") == uuid }
                        .path("privateWidgetDefinitions")
                )
            }
            // Not shared on its own
            fun share(input: String) = run(
                """
                    mutation {
                        shareDashboard(input: {uuid: "$uuid"$input}) {
                            errors {
                                message
                            }
                            dashboard {
                                userScope
                                privateWidgetDefinitions {
                                    id
                                }
                            }
                        }
                    }
                """
            ).path("shareDashboard")
            assertEquals(
                listOf(
                    mapOf(
                        "message" to "A shared dashboard uses only shared widget definitions. " +
                                "These ones are private: $name."
                    )
                ).asJson(),
                share("").path("errors")
            )
            assertEquals(WidgetDefinitionScope.PRIVATE, widgetDefinitionService.getDefinition(id).scope)
            // Shared with its definitions
            assertEquals(
                mapOf(
                    "errors" to null,
                    "dashboard" to mapOf(
                        "userScope" to "SHARED",
                        "privateWidgetDefinitions" to emptyList<Any>(),
                    ),
                ).asJson(),
                share(", shareWidgetDefinitions: true")
            )
            assertEquals(WidgetDefinitionScope.SHARED, widgetDefinitionService.getDefinition(id).scope)
        }
    }

    /**
     * A query asking for a mutation, with a variable which is not declared, and a view using a
     * block which does not exist and a path which is no JSON Pointer.
     */
    private val invalid = """
        query: "mutation (${'$'}name: String!) { deleteWidgetDefinition(input: {id: ${'$'}name}) { errors { message } } }",
        view: ${'$'}view
    """

    private val invalidView = mapOf(
        "version" to 1,
        "blocks" to listOf(
            mapOf("type" to "test/Nope"),
            mapOf(
                "type" to SampleTestBlock.KEY,
                "options" to mapOf("value" to mapOf("\$path" to "projects")),
            ),
        ),
    )

    private val expectedProblems = setOf(
        "QUERY_NOT_A_QUERY" to "/query",
        "QUERY_VARIABLE_UNDECLARED" to "/query",
        "VIEW_UNKNOWN_BLOCK" to "/view/blocks/0/type",
        "VIEW_POINTER" to "/view/blocks/1/options/value/${'$'}path",
    )

    private fun JsonNode.problems(): Set<Pair<String, String>> =
        path("problems").values().map { it.getRequiredTextField("code") to it.getRequiredTextField("location") }.toSet()

    private fun validation(input: String, view: Any? = null): JsonNode =
        run(
            """
                query${if (view != null) "(${'$'}view: JSON)" else ""} {
                    widgetDefinitionValidation(input: $input) {
                        valid
                        problems {
                            location
                            code
                            message
                            line
                            column
                        }
                    }
                }
            """,
            if (view != null) mapOf("view" to view) else emptyMap(),
        ).path("widgetDefinitionValidation")

    @Test
    fun `A draft with problems is not published, and the payload lists them all`() {
        user().run {
            val id = definition("createWidgetDefinitionDraft", """{name: "${uid("wd_")}", $invalid}""", invalidView)
                .getRequiredTextField("id")
            val payload = mutation("publishWidgetDefinition", """{id: "$id"}""")

            assertTrue(payload.path("widgetDefinition").isNull, "Nothing is published: $payload")
            assertEquals(
                WidgetDefinitionInvalidException::class.java.name,
                payload.path("errors").values().single().getRequiredTextField("exception")
            )
            assertEquals(expectedProblems, payload.problems())
            val notAQuery = payload.path("problems").values().first { it.getRequiredTextField("code") == "QUERY_NOT_A_QUERY" }
            assertEquals(1, notAQuery.path("line").asInt())
            assertEquals(
                "A widget only reads: a mutation is refused, only a query is accepted.",
                notAQuery.getRequiredTextField("message")
            )

            assertEquals(WidgetDefinitionState.DRAFT, widgetDefinitionService.getDefinition(id).state)
        }
    }

    @Test
    fun `A draft with a valid query and a valid view is published`() {
        user().run {
            val id = definition(
                "createWidgetDefinitionDraft",
                """
                    {
                        name: "${uid("wd_")}",
                        query: "query (${'$'}p: String!, ${'$'}b: String!) { branches(project: ${'$'}p, name: ${'$'}b) { name } }",
                        variables: [
                            {
                                name: "branch",
                                label: "Branch",
                                type: BRANCH,
                                required: true,
                                targets: { project: "p", branch: "b" }
                            }
                        ],
                        view: ${'$'}view
                    }
                """,
                mapOf(
                    "version" to 1,
                    "blocks" to listOf(
                        mapOf(
                            "type" to SampleTestBlock.KEY,
                            "repeat" to mapOf("\$path" to "/branches"),
                            "options" to mapOf("value" to mapOf("\$item" to "/name")),
                        )
                    ),
                ),
            ).getRequiredTextField("id")
            val payload = mutation("publishWidgetDefinition", """{id: "$id"}""")
            assertTrue(payload.path("problems").isNull, "No problem: $payload")
            assertEquals("PUBLISHED", payload.path("widgetDefinition").getRequiredTextField("state"))
        }
    }

    @Test
    fun `A query deeper than the configured limit is not published`() {
        user().run {
            val limits = ontrackConfigProperties.graphql.limits
            val maxDepth = limits.maxDepth
            // Deeper than the mutation which publishes it, on which the limits apply as well
            val id = definition(
                "createWidgetDefinitionDraft",
                """{
                    name: "${uid("wd_")}",
                    query: "{ projects { branches { project { name } } } }",
                    view: {version: 1, blocks: []}
                }"""
            ).getRequiredTextField("id")
            try {
                limits.maxDepth = 3
                assertEquals(
                    setOf("QUERY_LIMIT" to "/query"),
                    mutation("publishWidgetDefinition", """{id: "$id"}""").problems()
                )
            } finally {
                limits.maxDepth = maxDepth
            }
            definition("publishWidgetDefinition", """{id: "$id"}""")
        }
    }

    @Test
    fun `A content is validated without being saved or published, with the verdict of a publication`() {
        user().run {
            val name = uid("wd_")
            val validation = validation("""{name: "$name", $invalid}""", invalidView)
            assertFalse(validation.path("valid").asBoolean())
            assertEquals(expectedProblems, validation.problems())
            // Nothing was saved
            assertEquals(emptyList(), widgetDefinitionService.findDefinitions().filter { it.name == name })
        }
    }

    @Test
    fun `A content without any problem is valid`() {
        user().run {
            val validation = validation("""{name: "Test", $PUBLISHABLE}""")
            assertTrue(validation.path("valid").asBoolean(), "Valid: $validation")
            assertEquals(emptySet(), validation.problems())
        }
    }

    @Test
    fun `A content with nothing but a name misses its query and its view`() {
        user().run {
            assertEquals(
                setOf("NAME_REQUIRED" to "/name", "QUERY_REQUIRED" to "/query", "VIEW_REQUIRED" to "/view"),
                validation("""{name: ""}""").problems()
            )
        }
    }

    companion object {
        /**
         * Query and view of a content which can be published
         */
        private const val PUBLISHABLE = """query: "{ projects { name } }", view: {version: 1, blocks: []}"""
    }

}
