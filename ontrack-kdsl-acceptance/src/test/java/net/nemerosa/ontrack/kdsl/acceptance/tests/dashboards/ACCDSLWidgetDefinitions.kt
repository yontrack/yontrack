package net.nemerosa.ontrack.kdsl.acceptance.tests.dashboards

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.kdsl.acceptance.tests.ACCProperties
import net.nemerosa.ontrack.kdsl.acceptance.tests.AbstractACCDSLTestSupport
import net.nemerosa.ontrack.kdsl.acceptance.tests.support.email
import net.nemerosa.ontrack.kdsl.acceptance.tests.support.uid
import net.nemerosa.ontrack.kdsl.connector.graphql.GraphQLClientException
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.DashboardContextUserScope
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.WidgetDefinitionProblemCode
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.WidgetDefinitionScope
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.WidgetDefinitionState
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.WidgetDefinitionVariableType
import net.nemerosa.ontrack.kdsl.spec.Ontrack
import net.nemerosa.ontrack.kdsl.spec.admin.admin
import net.nemerosa.ontrack.kdsl.spec.dashboards.CONFIGURABLE_WIDGET_KEY
import net.nemerosa.ontrack.kdsl.spec.dashboards.DashboardDetails
import net.nemerosa.ontrack.kdsl.spec.dashboards.WidgetDefinition
import net.nemerosa.ontrack.kdsl.spec.dashboards.WidgetDefinitionContent
import net.nemerosa.ontrack.kdsl.spec.dashboards.WidgetDefinitionProblemsException
import net.nemerosa.ontrack.kdsl.spec.dashboards.WidgetDefinitionVariable
import net.nemerosa.ontrack.kdsl.spec.dashboards.applyDashboards
import net.nemerosa.ontrack.kdsl.spec.dashboards.configurableWidget
import net.nemerosa.ontrack.kdsl.spec.dashboards.createWidgetDefinitionDraft
import net.nemerosa.ontrack.kdsl.spec.dashboards.dashboards
import net.nemerosa.ontrack.kdsl.spec.dashboards.deleteDashboard
import net.nemerosa.ontrack.kdsl.spec.dashboards.deleteWidgetDefinition
import net.nemerosa.ontrack.kdsl.spec.dashboards.exportDashboard
import net.nemerosa.ontrack.kdsl.spec.dashboards.findDashboard
import net.nemerosa.ontrack.kdsl.spec.dashboards.findWidgetDefinition
import net.nemerosa.ontrack.kdsl.spec.dashboards.openWidgetDefinitionDraft
import net.nemerosa.ontrack.kdsl.spec.dashboards.publishWidgetDefinition
import net.nemerosa.ontrack.kdsl.spec.dashboards.saveDashboard
import net.nemerosa.ontrack.kdsl.spec.dashboards.saveWidgetDefinitionDraft
import net.nemerosa.ontrack.kdsl.spec.dashboards.shareDashboard
import net.nemerosa.ontrack.kdsl.spec.dashboards.shareWidgetDefinition
import net.nemerosa.ontrack.kdsl.spec.dashboards.validateWidgetDefinition
import net.nemerosa.ontrack.kdsl.spec.dashboards.widgetDefinitions
import net.nemerosa.ontrack.kdsl.spec.withToken
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Widget definitions through the API (#2240): their life from a draft to a dashboard, who sees and
 * deletes them, and how they travel with a dashboard, shared or exported.
 *
 * Every test works as accounts of its own, so that what one of them sees says something. The
 * acceptance tests do not depend on `ontrack-model`, so the role ID is spelled out here:
 * `Roles.GLOBAL_PARTICIPANT`, which grants the edition and the sharing of dashboards whatever the
 * security settings of the instance. Deleting the shared definition of somebody else takes an
 * administrator, which is what the `ontrack` of the test is.
 */
class ACCDSLWidgetDefinitions : AbstractACCDSLTestSupport() {

    /**
     * What the tests leave behind, removed last in first out, so that the shared dashboards and
     * definitions of a test are not in the libraries of the next ones.
     */
    private val cleanups = ArrayDeque<() -> Unit>()

    @AfterEach
    fun cleanup() {
        while (cleanups.isNotEmpty()) {
            runCatching(cleanups.removeLast())
        }
    }

    @Test
    fun `A draft is published, then placed on a dashboard`() {
        val user = participant()
        val content = content()

        val draft = user.draft(content)
        assertEquals(WidgetDefinitionState.DRAFT, draft.state)
        assertEquals(WidgetDefinitionScope.PRIVATE, draft.scope)
        assertEquals(content, draft.content, "The content comes back as it was sent, bindings included")
        assertTrue(draft.authorizations.edit, "The author edits their draft")
        assertFalse(draft.authorizations.share, "A draft is not shared")

        // A draft is not placed on a dashboard
        val refused = assertFailsWith<GraphQLClientException> {
            user.dashboardWith(draft)
        }
        assertContains(refused, "The widget definition ${draft.id} does not exist, is not published or cannot be seen.")

        val published = user.publishWidgetDefinition(draft.id)
        assertEquals(draft.id, published.id, "A new definition keeps the ID of its draft")
        assertEquals(WidgetDefinitionState.PUBLISHED, published.state)
        assertEquals(WidgetDefinitionScope.PRIVATE, published.scope)
        assertEquals(content, published.content)
        assertTrue(
            published.id in user.widgetDefinitions(state = WidgetDefinitionState.PUBLISHED).map { it.id },
            "The published definition is in the library of its owner"
        )
        assertFalse(
            published.id in user.widgetDefinitions(state = WidgetDefinitionState.DRAFT).map { it.id },
            "It is not a draft any longer"
        )

        val dashboard = user.dashboardWith(published, variables = mapOf("pattern" to "yon"))
        val widget = dashboard.widgets.single()
        assertEquals(CONFIGURABLE_WIDGET_KEY, widget.key)
        assertEquals(
            mapOf("definition" to published.id, "variables" to mapOf("pattern" to "yon")).asJson(),
            widget.config
        )
        assertEquals(DashboardContextUserScope.PRIVATE, dashboard.userScope)
        assertEquals(listOf(published.id), dashboard.privateWidgetDefinitions.map { it.id })
    }

    @Test
    fun `A draft opened on a published definition does not change the dashboards until it is published`() {
        val user = participant()
        val original = content()
        val definition = user.published(original)
        val dashboard = user.dashboardWith(definition)

        val draft = user.openWidgetDefinitionDraft(definition.id)
        assertNotEquals(definition.id, draft.id, "The draft is another object than the definition")
        assertEquals(WidgetDefinitionState.DRAFT, draft.state)
        assertEquals(definition.id, draft.draftOf)
        assertEquals(original, draft.content, "The draft starts from the content of the definition")
        assertEquals(draft.id, user.openWidgetDefinitionDraft(definition.id).id, "One draft per definition")

        val changed = original.copy(
            description = "Number of projects, all of them",
            query = "{ projects { id name } }",
            variables = emptyList(),
            view = statView(title = "All projects"),
        )
        user.saveWidgetDefinitionDraft(draft.id, changed)

        // The dashboard still points at the definition, and the definition is what it was
        val untouched = assertNotNull(user.findWidgetDefinition(definition.id))
        assertEquals(original, untouched.content, "Saving the draft does not change the definition")
        assertEquals(WidgetDefinitionState.PUBLISHED, untouched.state)
        assertEquals(draft.id, untouched.draftId, "The definition tells its author about the draft")
        assertEquals(dashboard.widgets, user.dashboard(dashboard.uuid).widgets)

        val republished = user.publishWidgetDefinition(draft.id)
        assertEquals(definition.id, republished.id, "The definition keeps its ID")
        assertEquals(changed, republished.content)
        assertNull(republished.draftId, "The draft is gone once published")
        assertNull(user.findWidgetDefinition(draft.id), "The draft is gone once published")
        // The dashboard was not saved again: the same widget now shows the new content
        assertEquals(dashboard.widgets, user.dashboard(dashboard.uuid).widgets)
        assertEquals(changed, user.findWidgetDefinition(definition.id)?.content)
    }

    @Test
    fun `A draft whose query is a mutation is not published`() {
        val user = participant()
        val projectName = uid("not_created_")
        val content = content().copy(
            query = "mutation { createProject(input: {name: \"$projectName\"}) { project { id } } }",
            variables = emptyList(),
        )

        val problems = user.validateWidgetDefinition(content)
        assertEquals(
            listOf("/query" to WidgetDefinitionProblemCode.QUERY_NOT_A_QUERY),
            problems.map { it.location to it.code },
            "The validation says what the publication will refuse: $problems"
        )

        val draft = user.draft(content)
        val refused = assertFailsWith<WidgetDefinitionProblemsException> {
            user.publishWidgetDefinition(draft.id)
        }
        assertEquals(problems, refused.problems, "The publication reports what the validation does")
        assertEquals(WidgetDefinitionState.DRAFT, user.findWidgetDefinition(draft.id)?.state, "It stays a draft")
        assertNull(ontrack.findProjectByName(projectName), "The mutation was not run")
    }

    @Test
    fun `A draft whose view is not valid is not published`() {
        val user = participant()
        val content = content().copy(
            view = mapOf(
                "version" to 1,
                "blocks" to listOf(mapOf("type" to "NoSuchBlock", "options" to emptyMap<String, Any>())),
            ).asJson(),
        )

        val problems = user.validateWidgetDefinition(content)
        assertEquals(
            listOf("/view/blocks/0/type" to WidgetDefinitionProblemCode.VIEW_UNKNOWN_BLOCK),
            problems.map { it.location to it.code },
            "The validation says what the publication will refuse: $problems"
        )

        val draft = user.draft(content)
        val refused = assertFailsWith<WidgetDefinitionProblemsException> {
            user.publishWidgetDefinition(draft.id)
        }
        assertEquals(problems, refused.problems, "The publication reports what the validation does")
        assertEquals(WidgetDefinitionState.DRAFT, user.findWidgetDefinition(draft.id)?.state, "It stays a draft")

        // A valid content has no problem, and is published
        val fixed = content()
        assertEquals(emptyList(), user.validateWidgetDefinition(fixed))
        user.saveWidgetDefinitionDraft(draft.id, fixed)
        assertEquals(WidgetDefinitionState.PUBLISHED, user.publishWidgetDefinition(draft.id).state)
    }

    @Test
    fun `A private definition is seen by its owner only, until it is shared`() {
        val owner = participant()
        val other = participant()
        val definition = owner.published()
        val draft = owner.draft()

        assertTrue(definition.authorizations.share, "Its owner can share it")
        assertNull(other.findWidgetDefinition(definition.id), "A private definition is not seen by another user")
        assertNull(other.findWidgetDefinition(draft.id), "A draft is not seen by another user")
        val seenByOther = other.widgetDefinitions().map { it.id }
        assertFalse(definition.id in seenByOther, "A private definition is not listed for another user")
        assertFalse(draft.id in seenByOther, "A draft is not listed for another user")
        // What is not seen is neither placed on a dashboard, nor edited, nor shared, nor deleted
        assertFailsWith<GraphQLClientException> { other.dashboardWith(definition) }
        assertFailsWith<GraphQLClientException> { other.openWidgetDefinitionDraft(definition.id) }
        assertFailsWith<GraphQLClientException> { other.shareWidgetDefinition(definition.id) }
        assertFailsWith<GraphQLClientException> { other.deleteWidgetDefinition(definition.id) }
        assertNotNull(owner.findWidgetDefinition(definition.id), "It is still there for its owner")

        val shared = owner.shareWidgetDefinition(definition.id)
        assertEquals(definition.id, shared.id)
        assertEquals(WidgetDefinitionScope.SHARED, shared.scope)
        assertFalse(shared.authorizations.share, "It is shared once")

        val seen = assertNotNull(other.findWidgetDefinition(definition.id), "A shared definition is seen by everybody")
        assertEquals(shared.content, seen.content)
        assertEquals(shared.owner, seen.owner, "Whoever sees a definition sees who owns it")
        assertTrue(
            definition.id in other.widgetDefinitions(scope = WidgetDefinitionScope.SHARED).map { it.id },
            "A shared definition is listed for everybody"
        )
        assertNull(other.findWidgetDefinition(draft.id), "The drafts of its owner stay private")
        // ... and placed on the dashboard of anybody
        val dashboard = other.dashboardWith(shared)
        assertEquals(emptyList(), dashboard.privateWidgetDefinitions, "A shared definition is not a private one")
    }

    @Test
    fun `A shared definition is deleted by its owner or by an administrator, not by another user`() {
        val owner = participant()
        val other = participant()
        val definition = owner.shared()

        val seen = assertNotNull(other.findWidgetDefinition(definition.id))
        assertFalse(seen.authorizations.delete, "Another user does not delete the shared definition of somebody")
        assertFailsWith<GraphQLClientException> { other.deleteWidgetDefinition(definition.id) }
        assertNotNull(owner.findWidgetDefinition(definition.id), "It was not deleted")

        // The administrator deletes any shared definition
        val seenByAdmin = assertNotNull(ontrack.findWidgetDefinition(definition.id))
        assertTrue(seenByAdmin.authorizations.delete, "An administrator deletes any shared definition")
        ontrack.deleteWidgetDefinition(definition.id)
        assertNull(owner.findWidgetDefinition(definition.id), "It is gone for its owner")
        assertNull(other.findWidgetDefinition(definition.id), "It is gone for everybody")

        // ... but never sees a private one, nor deletes it
        val private = owner.published()
        assertNull(ontrack.findWidgetDefinition(private.id), "A private definition is private, administrator or not")
        assertFailsWith<GraphQLClientException> { ontrack.deleteWidgetDefinition(private.id) }
        assertTrue(private.authorizations.delete, "The owner deletes their own definition")
        owner.deleteWidgetDefinition(private.id)
        assertNull(owner.findWidgetDefinition(private.id))
    }

    @Test
    fun `A definition placed on dashboards is not deleted, and the refusal counts them`() {
        val owner = participant()
        val other = participant()
        val definition = owner.shared()
        val ownDashboard = owner.dashboardWith(definition)
        val otherDashboard = other.dashboardWith(definition)

        // The private dashboard of another user counts, for the owner and for the administrator
        listOf(owner, ontrack).forEach { client ->
            val refused = assertFailsWith<GraphQLClientException> {
                client.deleteWidgetDefinition(definition.id)
            }
            assertContains(
                refused,
                "The widget definition \"${definition.name}\" cannot be deleted: it is used by 2 dashboards."
            )
        }
        assertNotNull(owner.findWidgetDefinition(definition.id), "It was not deleted")

        other.deleteDashboard(otherDashboard.uuid)
        val refused = assertFailsWith<GraphQLClientException> {
            owner.deleteWidgetDefinition(definition.id)
        }
        assertContains(
            refused,
            "The widget definition \"${definition.name}\" cannot be deleted: it is used by 1 dashboard."
        )

        // No dashboard left: it is deleted
        owner.deleteDashboard(ownDashboard.uuid)
        owner.deleteWidgetDefinition(definition.id)
        assertNull(owner.findWidgetDefinition(definition.id))
    }

    @Test
    fun `A dashboard with private definitions is shared together with them, or not at all`() {
        val owner = participant()
        val other = participant()
        val private = owner.published()
        val alreadyShared = owner.shared()
        val dashboard = owner.dashboardWith(private, alreadyShared)
        assertEquals(listOf(private.id), dashboard.privateWidgetDefinitions.map { it.id })

        // Sharing the dashboard alone would leave the other users with a widget they cannot see
        val refused = assertFailsWith<GraphQLClientException> {
            owner.shareDashboard(dashboard.uuid)
        }
        assertContains(
            refused,
            "A shared dashboard uses only shared widget definitions. These ones are private: ${private.name}."
        )
        assertEquals(DashboardContextUserScope.PRIVATE, owner.dashboard(dashboard.uuid).userScope)
        assertEquals(WidgetDefinitionScope.PRIVATE, owner.findWidgetDefinition(private.id)?.scope)
        assertNull(other.findDashboard(dashboard.uuid), "The dashboard is still private")

        owner.shareDashboard(dashboard.uuid, shareWidgetDefinitions = true)

        val shared = owner.dashboard(dashboard.uuid)
        assertEquals(DashboardContextUserScope.SHARED, shared.userScope)
        assertEquals(emptyList(), shared.privateWidgetDefinitions, "No private definition left on it")
        assertEquals(dashboard.widgets, shared.widgets, "The widgets are what they were")
        // The other users see the dashboard and every definition on it
        val seen = assertNotNull(other.findDashboard(dashboard.uuid), "The dashboard is seen by everybody")
        assertEquals(dashboard.widgets, seen.widgets)
        listOf(private, alreadyShared).forEach {
            assertEquals(WidgetDefinitionScope.SHARED, other.findWidgetDefinition(it.id)?.scope)
        }

        // A shared dashboard does not take a private definition afterwards
        val late = owner.published()
        assertFailsWith<GraphQLClientException> {
            owner.saveDashboard(
                uuid = dashboard.uuid,
                name = dashboard.name,
                userScope = DashboardContextUserScope.SHARED,
                widgets = dashboard.widgets + configurableWidget(uuid = uuid(), definition = late.id),
            )
        }
        assertEquals(dashboard.widgets, owner.dashboard(dashboard.uuid).widgets)
    }

    @Test
    fun `A dashboard is exported with its definitions, and imported with them`() {
        val owner = participant()
        val other = participant()
        val definition = owner.shared()
        val variables = mapOf("pattern" to "yon")
        val dashboard = owner.dashboardWith(
            definition,
            userScope = DashboardContextUserScope.SHARED,
            variables = variables,
        )

        val yaml = assertNotNull(owner.exportDashboard(dashboard.uuid))
        assertTrue(definition.name in yaml, "The definition is embedded, and referred to by name:\n$yaml")
        assertTrue("widgetDefinitions" in yaml, "The definition is embedded:\n$yaml")
        assertFalse(definition.id in yaml, "No ID of a definition in the export:\n$yaml")
        assertFalse(dashboard.uuid in yaml, "No ID of a dashboard in the export:\n$yaml")

        // Nothing left of them on the instance
        owner.deleteDashboard(dashboard.uuid)
        owner.deleteWidgetDefinition(definition.id)
        assertNull(other.sharedDefinitionByName(definition.name))

        // Somebody else imports the file
        val imported = other.applyDashboards(yaml).single()
        cleanups += { ontrack.deleteDashboard(imported.uuid) }
        assertEquals(dashboard.name, imported.name)
        assertEquals(DashboardContextUserScope.SHARED, imported.userScope)

        // The definition is back, shared and published, with the same content
        val recreated = assertNotNull(
            owner.sharedDefinitionByName(definition.name),
            "The definition is back, for everybody"
        )
        cleanups += { ontrack.deleteWidgetDefinition(recreated.id) }
        assertEquals(WidgetDefinitionState.PUBLISHED, recreated.state)
        assertEquals(definition.content, recreated.content)
        // ... and the dashboard uses it, with the same values
        val widget = owner.dashboard(imported.uuid).widgets.single()
        assertEquals(CONFIGURABLE_WIDGET_KEY, widget.key)
        assertEquals(mapOf("definition" to recreated.id, "variables" to variables).asJson(), widget.config)
        // The export of what was imported is the file
        assertEquals(yaml, owner.exportDashboard(imported.uuid))

        // Importing the file again changes the definition in place
        val changedYaml = yaml.replace(definition.content.description, "Changed by the import")
        assertNotEquals(yaml, changedYaml)
        assertEquals(imported.uuid, other.applyDashboards(changedYaml).single().uuid)
        val changed = assertNotNull(owner.findWidgetDefinition(recreated.id), "The definition keeps its ID")
        assertEquals("Changed by the import", changed.content.description)
    }

    @Test
    fun `A dashboard is not imported when its definition is neither in the file nor on the instance`() {
        val user = participant()
        val dashboardName = uid("dash_")
        val definitionName = uid("wd_")
        val yaml = """
            - name: "$dashboardName"
              widgets:
                - key: $CONFIGURABLE_WIDGET_KEY
                  layout: {x: 0, y: 0, w: 12, h: 20}
                  config:
                    definition: "$definitionName"
                    variables: {}
        """.trimIndent()

        val refused = assertFailsWith<GraphQLClientException> {
            user.applyDashboards(yaml)
        }
        assertContains(
            refused,
            "The widget definition \"$definitionName\" is neither in the file nor an existing published definition which can be seen."
        )
        assertFalse(dashboardName in user.dashboards().map { it.name }, "The dashboard was not imported")
    }

    /**
     * A client connected as a new account, which holds the participant role.
     */
    private fun participant(): Ontrack {
        val account = ontrack.admin.createUser(email = email())
        ontrack.admin.grantGlobalRoleToAccount(account, GLOBAL_PARTICIPANT)
        return ontrack.withToken(ACCProperties.getOrCreateToken(username = account.email))
    }

    /**
     * A content which can be published: a query with a variable, and a view with a binding.
     */
    private fun content() = WidgetDefinitionContent(
        name = uid("wd_"),
        description = "Number of projects whose name matches",
        query = "query(\$pattern: String) { projects(pattern: \$pattern) { name } }",
        variables = listOf(
            WidgetDefinitionVariable(
                name = "pattern",
                label = "Pattern",
                type = WidgetDefinitionVariableType.STRING,
            ),
        ),
        view = statView(title = "Projects"),
    )

    private fun statView(title: String) = mapOf(
        "version" to 1,
        "blocks" to listOf(
            mapOf(
                "type" to "Stat",
                "options" to mapOf(
                    "title" to title,
                    "value" to mapOf(
                        "\$path" to "/projects",
                        "transforms" to listOf(mapOf("type" to "count")),
                    ),
                ),
            ),
        ),
    ).asJson()

    private fun Ontrack.draft(content: WidgetDefinitionContent = content()): WidgetDefinition =
        createWidgetDefinitionDraft(content).also { draft ->
            cleanups += { deleteWidgetDefinition(draft.id) }
        }

    private fun Ontrack.published(content: WidgetDefinitionContent = content()): WidgetDefinition =
        publishWidgetDefinition(draft(content).id)

    private fun Ontrack.shared(content: WidgetDefinitionContent = content()): WidgetDefinition =
        shareWidgetDefinition(published(content).id)

    /**
     * Saves a dashboard of this account with one configurable widget per definition, and reads
     * it back.
     */
    private fun Ontrack.dashboardWith(
        vararg definitions: WidgetDefinition,
        userScope: DashboardContextUserScope = DashboardContextUserScope.PRIVATE,
        variables: Map<String, Any?> = emptyMap(),
    ): DashboardDetails {
        val uuid = uuid()
        saveDashboard(
            uuid = uuid,
            name = uid("dash_"),
            userScope = userScope,
            widgets = definitions.map {
                configurableWidget(uuid = uuid(), definition = it.id, variables = variables)
            },
        )
        cleanups += { deleteDashboard(uuid) }
        return dashboard(uuid)
    }

    private fun Ontrack.dashboard(uuid: String): DashboardDetails =
        assertNotNull(findDashboard(uuid), "The dashboard $uuid is seen")

    /**
     * The API finds a definition by its ID only: by name, it is looked for in the library.
     */
    private fun Ontrack.sharedDefinitionByName(name: String): WidgetDefinition? =
        widgetDefinitions(state = WidgetDefinitionState.PUBLISHED, scope = WidgetDefinitionScope.SHARED)
            .find { it.name == name }

    private fun uuid(): String = UUID.randomUUID().toString()

    private fun assertContains(exception: Exception, message: String) {
        assertTrue(
            exception.message?.contains(message) == true,
            "Expected the error to hold:\n$message\nbut was:\n${exception.message}"
        )
    }

    companion object {
        private const val GLOBAL_PARTICIPANT = "PARTICIPANT"
    }
}
