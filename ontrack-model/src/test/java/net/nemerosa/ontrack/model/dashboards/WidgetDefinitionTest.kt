package net.nemerosa.ontrack.model.dashboards

import net.nemerosa.ontrack.json.asJson
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class WidgetDefinitionTest {

    private val content = WidgetDefinitionContent(
        name = "Last builds",
        description = "Last builds of a branch",
        query = "query(\$project: String!) { projects(name: \$project) { name } }",
        variables = listOf(
            WidgetDefinitionVariable(
                name = "project",
                label = "Project",
                type = WidgetDefinitionVariableType.PROJECT,
                required = true,
                targets = WidgetDefinitionVariableTargets(project = "project"),
            )
        ),
        view = mapOf("blocks" to emptyList<String>()).asJson(),
    )

    private val otherContent = WidgetDefinitionContent(
        name = "Latest builds",
        description = "",
        query = "{ projects { name } }",
        variables = emptyList(),
        view = mapOf("blocks" to listOf("stat")).asJson(),
    )

    @Test
    fun `A new definition is a private draft of its author`() {
        val draft = WidgetDefinition.draft(id = "d1", owner = 10, content = content)
        assertEquals("d1", draft.id)
        assertEquals(10, draft.owner)
        assertEquals(WidgetDefinitionState.DRAFT, draft.state)
        assertEquals(WidgetDefinitionScope.PRIVATE, draft.scope)
        assertNull(draft.draftOf)
        assertEquals(content, draft.content)
    }

    @Test
    fun `Saving a draft overwrites its content and nothing else`() {
        val draft = WidgetDefinition.draft(id = "d1", owner = 10, content = content)
        val saved = draft.withContent(otherContent)
        assertEquals(otherContent, saved.content)
        assertEquals(draft.copy(
            name = "Latest builds",
            description = "",
            query = "{ projects { name } }",
            variables = emptyList(),
            view = mapOf("blocks" to listOf("stat")).asJson(),
        ), saved)
    }

    @Test
    fun `The content of a published definition cannot be overwritten`() {
        val published = WidgetDefinition.draft(id = "d1", owner = 10, content = content).publish()
        assertFailsWith<WidgetDefinitionNotDraftException> {
            published.withContent(otherContent)
        }
    }

    @Test
    fun `Publishing a new draft keeps its id, its owner and its content, as a private definition`() {
        val published = WidgetDefinition.draft(id = "d1", owner = 10, content = content).publish()
        assertEquals("d1", published.id)
        assertEquals(10, published.owner)
        assertEquals(WidgetDefinitionState.PUBLISHED, published.state)
        assertEquals(WidgetDefinitionScope.PRIVATE, published.scope)
        assertEquals(content, published.content)
    }

    @Test
    fun `A published definition cannot be published again`() {
        val published = WidgetDefinition.draft(id = "d1", owner = 10, content = content).publish()
        assertFailsWith<WidgetDefinitionNotDraftException> {
            published.publish()
        }
    }

    @Test
    fun `A draft without a name cannot be published`() {
        val draft = WidgetDefinition.draft(id = "d1", owner = 10, content = content.copy(name = "  "))
        assertFailsWith<WidgetDefinitionNameRequiredException> {
            draft.publish()
        }
    }

    @Test
    fun `Sharing a published definition`() {
        val shared = WidgetDefinition.draft(id = "d1", owner = 10, content = content).publish().share()
        assertEquals(WidgetDefinitionScope.SHARED, shared.scope)
        assertEquals(WidgetDefinitionState.PUBLISHED, shared.state)
        assertEquals(10, shared.owner)
    }

    @Test
    fun `A draft cannot be shared`() {
        assertFailsWith<WidgetDefinitionNotPublishedException> {
            WidgetDefinition.draft(id = "d1", owner = 10, content = content).share()
        }
    }

    @Test
    fun `A shared definition cannot be shared again`() {
        val shared = WidgetDefinition.draft(id = "d1", owner = 10, content = content).publish().share()
        assertFailsWith<WidgetDefinitionAlreadySharedException> {
            shared.share()
        }
    }

    @Test
    fun `Editing a published definition opens a private draft beside it, with the same content`() {
        val shared = WidgetDefinition.draft(id = "d1", owner = 10, content = content).publish().share()
        val draft = shared.openDraft(id = "d2", owner = 20)
        assertEquals("d2", draft.id)
        assertEquals(20, draft.owner)
        assertEquals(WidgetDefinitionState.DRAFT, draft.state)
        assertEquals(WidgetDefinitionScope.PRIVATE, draft.scope)
        assertEquals("d1", draft.draftOf)
        assertEquals(content, draft.content)
    }

    @Test
    fun `A draft cannot be opened on a draft`() {
        assertFailsWith<WidgetDefinitionNotPublishedException> {
            WidgetDefinition.draft(id = "d1", owner = 10, content = content).openDraft(id = "d2", owner = 10)
        }
    }

    @Test
    fun `Publishing a draft opened on a published definition replaces its content and keeps its id, owner and scope`() {
        val shared = WidgetDefinition.draft(id = "d1", owner = 10, content = content).publish().share()
        val draft = shared.openDraft(id = "d2", owner = 20).withContent(otherContent)
        val replaced = draft.publishOver(shared)
        assertEquals("d1", replaced.id)
        assertEquals(10, replaced.owner)
        assertEquals(WidgetDefinitionScope.SHARED, replaced.scope)
        assertEquals(WidgetDefinitionState.PUBLISHED, replaced.state)
        assertNull(replaced.draftOf)
        assertEquals(otherContent, replaced.content)
    }

    @Test
    fun `A draft opened on a published definition is not published on its own`() {
        val published = WidgetDefinition.draft(id = "d1", owner = 10, content = content).publish()
        val draft = published.openDraft(id = "d2", owner = 10)
        assertFailsWith<IllegalStateException> {
            draft.publish()
        }
    }

    @Test
    fun `A draft is published only over the definition it was opened on`() {
        val published = WidgetDefinition.draft(id = "d1", owner = 10, content = content).publish()
        val other = WidgetDefinition.draft(id = "d3", owner = 10, content = otherContent).publish()
        val draft = published.openDraft(id = "d2", owner = 10)
        assertFailsWith<IllegalStateException> {
            draft.publishOver(other)
        }
    }

    @Test
    fun `Visibility - a shared definition is seen by all, a private one and a draft by their owner only`() {
        val draft = WidgetDefinition.draft(id = "d1", owner = 10, content = content)
        val private = draft.publish()
        val shared = private.share()
        val draftOnShared = shared.openDraft(id = "d2", owner = 20)

        assertEquals(true, draft.isVisibleBy(10))
        assertEquals(false, draft.isVisibleBy(20))
        assertEquals(false, draft.isVisibleBy(null))

        assertEquals(true, private.isVisibleBy(10))
        assertEquals(false, private.isVisibleBy(20))

        assertEquals(true, shared.isVisibleBy(10))
        assertEquals(true, shared.isVisibleBy(20))
        assertEquals(true, shared.isVisibleBy(null))

        assertEquals(false, draftOnShared.isVisibleBy(10))
        assertEquals(true, draftOnShared.isVisibleBy(20))
    }

}
