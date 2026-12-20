package net.nemerosa.ontrack.service.dashboards

import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.dashboards.*
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.settings.SecuritySettings
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.access.AccessDeniedException
import kotlin.test.*

@AsAdminTest
class WidgetDefinitionServiceIT : AbstractDSLTestSupport() {

    @Autowired
    private lateinit var widgetDefinitionService: WidgetDefinitionService

    @Autowired
    private lateinit var widgetDefinitionValidationService: WidgetDefinitionValidationService

    @Autowired
    private lateinit var draftListener: TestWidgetDefinitionDraftListener

    private fun content(name: String = uid("wd_")) = WidgetDefinitionContent(
        name = name,
        description = "Promotions of a branch",
        query = "query(\$p: String!, \$b: String!) { branches(project: \$p, name: \$b) { name } }",
        variables = listOf(
            WidgetDefinitionVariable(
                name = "branch",
                label = "Branch",
                type = WidgetDefinitionVariableType.BRANCH,
                required = true,
                default = mapOf("project" to "yontrack", "branch" to "main").asJson(),
                targets = WidgetDefinitionVariableTargets(project = "p", branch = "b"),
            ),
            WidgetDefinitionVariable(
                name = "period",
                label = "Period",
                type = WidgetDefinitionVariableType.CHOICE,
                default = "week".asJson(),
                choices = listOf("day", "week", "month"),
            ),
        ),
        // The blocks have their own tests: a view without any block is enough for a publication
        view = mapOf("version" to 1, "blocks" to emptyList<Any>()).asJson(),
    )

    private fun user(): Account = doCreateAccount()

    private fun <T> Account.run(code: () -> T): T = asFixedAccount(this, code)

    private fun Account.published(name: String = uid("wd_")): WidgetDefinition = run {
        widgetDefinitionService.publish(widgetDefinitionService.createDraft(content(name)).id)
    }

    private fun Account.shared(name: String = uid("wd_")): WidgetDefinition = run {
        widgetDefinitionService.share(published(name).id)
    }

    /**
     * Sharing is granted to all by default.
     */
    private fun withoutSharingForAll(code: () -> Unit) {
        withSettings<SecuritySettings> {
            asAdmin {
                settingsManagerService.saveSettings(SecuritySettings(grantDashboardSharingToAll = false))
            }
            code()
        }
    }

    /**
     * Edition is granted to all by default.
     */
    private fun withoutEditionForAll(code: () -> Unit) {
        withSettings<SecuritySettings> {
            asAdmin {
                settingsManagerService.saveSettings(SecuritySettings(grantDashboardEditionToAll = false))
            }
            code()
        }
    }

    @Test
    fun `A new definition is stored as a private draft with all its content`() {
        val author = user()
        val content = content()
        val draft = author.run { widgetDefinitionService.createDraft(content) }

        assertEquals(WidgetDefinitionState.DRAFT, draft.state)
        assertEquals(WidgetDefinitionScope.PRIVATE, draft.scope)
        assertEquals(author.id(), draft.owner)

        author.run {
            val stored = widgetDefinitionService.getDefinition(draft.id)
            assertEquals(draft, stored)
            assertEquals(content, stored.content)
        }
    }

    @Test
    fun `A draft is seen by its author only`() {
        val author = user()
        val draft = author.run { widgetDefinitionService.createDraft(content()) }

        author.run {
            assertNotNull(widgetDefinitionService.findDefinition(draft.id))
            assertTrue(widgetDefinitionService.findDefinitions().any { it.id == draft.id })
        }
        user().run {
            assertNull(widgetDefinitionService.findDefinition(draft.id))
            assertFalse(widgetDefinitionService.findDefinitions().any { it.id == draft.id })
            assertFailsWith<WidgetDefinitionNotFoundException> {
                widgetDefinitionService.saveDraft(draft.id, content())
            }
            assertFailsWith<WidgetDefinitionNotFoundException> {
                widgetDefinitionService.publish(draft.id)
            }
            assertFailsWith<WidgetDefinitionNotFoundException> {
                widgetDefinitionService.delete(draft.id)
            }
        }
        // ... not even by an administrator
        asAccountWithGlobalRole(Roles.GLOBAL_ADMINISTRATOR) {
            assertNull(widgetDefinitionService.findDefinition(draft.id))
        }
    }

    @Test
    fun `Saving a draft overwrites it, without any check of its content`() {
        val author = user()
        author.run {
            val draft = widgetDefinitionService.createDraft(content())
            val content = WidgetDefinitionContent(
                name = "",
                description = "",
                query = "not a query",
                variables = emptyList(),
                view = "not a view".asJson(),
            )
            val saved = widgetDefinitionService.saveDraft(draft.id, content)
            assertEquals(draft.id, saved.id)
            assertEquals(WidgetDefinitionState.DRAFT, saved.state)
            assertEquals(content, widgetDefinitionService.getDefinition(draft.id).content)
        }
    }

    @Test
    fun `Creating a definition needs the dashboard edition`() {
        withoutEditionForAll {
            user().run {
                assertFailsWith<AccessDeniedException> {
                    widgetDefinitionService.createDraft(content())
                }
            }
        }
    }

    @Test
    fun `Publishing a draft keeps its id and makes it a private published definition`() {
        val author = user()
        val draft = author.run { widgetDefinitionService.createDraft(content()) }
        val published = author.run { widgetDefinitionService.publish(draft.id) }

        assertEquals(draft.id, published.id)
        assertEquals(WidgetDefinitionState.PUBLISHED, published.state)
        assertEquals(WidgetDefinitionScope.PRIVATE, published.scope)
        assertEquals(draft.content, published.content)

        author.run {
            assertEquals(published, widgetDefinitionService.getDefinition(draft.id))
        }
        // Private: not for another user
        user().run {
            assertNull(widgetDefinitionService.findDefinition(draft.id))
        }
    }

    @Test
    fun `A published definition is not saved as a draft`() {
        val author = user()
        val published = author.published()
        author.run {
            assertFailsWith<WidgetDefinitionNotDraftException> {
                widgetDefinitionService.saveDraft(published.id, content())
            }
            assertFailsWith<WidgetDefinitionNotDraftException> {
                widgetDefinitionService.publish(published.id)
            }
        }
    }

    @Test
    fun `Listing the definitions by state and scope`() {
        val author = user()
        val draft = author.run { widgetDefinitionService.createDraft(content()) }
        val private = author.published()
        val shared = author.shared()
        val otherShared = user().shared()
        val otherPrivate = user().published()

        author.run {
            val all = widgetDefinitionService.findDefinitions().map { it.id }
            assertTrue(all.containsAll(listOf(draft.id, private.id, shared.id, otherShared.id)))
            assertFalse(otherPrivate.id in all)

            val names = widgetDefinitionService.findDefinitions().map { it.name }
            assertEquals(names.sorted(), names, "Sorted by name")

            val published = widgetDefinitionService.findDefinitions(state = WidgetDefinitionState.PUBLISHED)
                .map { it.id }
            assertTrue(published.containsAll(listOf(private.id, shared.id, otherShared.id)))
            assertFalse(draft.id in published, "A draft is never listed among the published definitions")

            assertEquals(
                listOf(draft.id),
                widgetDefinitionService.findDefinitions(state = WidgetDefinitionState.DRAFT).map { it.id }
            )

            assertEquals(
                setOf(draft.id, private.id),
                widgetDefinitionService.findDefinitions(scope = WidgetDefinitionScope.PRIVATE).map { it.id }.toSet()
            )

            val sharedIds = widgetDefinitionService.findDefinitions(scope = WidgetDefinitionScope.SHARED)
                .map { it.id }
            assertTrue(sharedIds.containsAll(listOf(shared.id, otherShared.id)))
            assertFalse(private.id in sharedIds)

            assertEquals(
                listOf(private.id),
                widgetDefinitionService.findDefinitions(
                    state = WidgetDefinitionState.PUBLISHED,
                    scope = WidgetDefinitionScope.PRIVATE,
                ).map { it.id }
            )
        }
    }

    @Test
    fun `Sharing a definition makes it visible to all`() {
        val author = user()
        val published = author.published()
        val shared = author.run { widgetDefinitionService.share(published.id) }

        assertEquals(published.id, shared.id)
        assertEquals(WidgetDefinitionScope.SHARED, shared.scope)
        user().run {
            assertEquals(shared, widgetDefinitionService.getDefinition(published.id))
        }
    }

    @Test
    fun `Sharing a definition needs the dashboard sharing`() {
        withoutSharingForAll {
            val author = user()
            val published = author.published()
            author.run {
                assertFailsWith<AccessDeniedException> {
                    widgetDefinitionService.share(published.id)
                }
                assertEquals(
                    WidgetDefinitionAuthorizations(edit = true, share = false, delete = true),
                    widgetDefinitionService.getAuthorizations(published)
                )
            }
        }
    }

    @Test
    fun `A draft is not shared`() {
        val author = user()
        author.run {
            val draft = widgetDefinitionService.createDraft(content())
            assertFailsWith<WidgetDefinitionNotPublishedException> {
                widgetDefinitionService.share(draft.id)
            }
        }
    }

    @Test
    fun `Editing a published definition opens one draft beside it and leaves it untouched`() {
        val author = user()
        val published = author.published()
        author.run {
            val draft = widgetDefinitionService.openDraft(published.id)
            assertNotEquals(published.id, draft.id)
            assertEquals(WidgetDefinitionState.DRAFT, draft.state)
            assertEquals(published.id, draft.draftOf)
            assertEquals(published.content, draft.content)

            // Saving the draft does not change the published definition
            val newContent = content(name = published.name).copy(query = "{ projects { name } }")
            widgetDefinitionService.saveDraft(draft.id, newContent)
            assertEquals(published, widgetDefinitionService.getDefinition(published.id))

            // One draft per definition
            assertEquals(draft.id, widgetDefinitionService.openDraft(published.id).id)
            assertEquals(draft.id, widgetDefinitionService.findDraftOf(published.id)?.id)
            assertEquals(newContent, widgetDefinitionService.findDraftOf(published.id)?.content)
        }
    }

    @Test
    fun `Publishing a draft opened on a published definition replaces its content, keeps its id and removes the draft`() {
        val author = user()
        val published = author.published()
        author.run {
            val draft = widgetDefinitionService.openDraft(published.id)
            val newContent = content(name = uid("renamed_")).copy(query = "{ projects { name } }")
            widgetDefinitionService.saveDraft(draft.id, newContent)

            val replaced = widgetDefinitionService.publish(draft.id)

            assertEquals(published.id, replaced.id)
            assertEquals(WidgetDefinitionState.PUBLISHED, replaced.state)
            assertEquals(newContent, replaced.content)
            assertEquals(replaced, widgetDefinitionService.getDefinition(published.id))
            assertNull(widgetDefinitionService.findDefinition(draft.id), "The draft is gone")
            assertNull(widgetDefinitionService.findDraftOf(published.id))
        }
    }

    @Test
    fun `A shared definition is edited by another user who can share, and remains its owner's`() {
        val owner = user()
        val shared = owner.shared()
        val editor = user()
        editor.run {
            assertEquals(
                WidgetDefinitionAuthorizations(edit = true, share = false, delete = false),
                widgetDefinitionService.getAuthorizations(shared)
            )
            val draft = widgetDefinitionService.openDraft(shared.id)
            assertEquals(editor.id(), draft.owner)
            widgetDefinitionService.saveDraft(draft.id, draft.content.copy(description = "Edited"))
            val replaced = widgetDefinitionService.publish(draft.id)
            assertEquals(shared.id, replaced.id)
            assertEquals(owner.id(), replaced.owner)
            assertEquals(WidgetDefinitionScope.SHARED, replaced.scope)
            assertEquals("Edited", replaced.description)
        }
    }

    @Test
    fun `The draft opened on a shared definition is its author's only, and there is only one`() {
        val owner = user()
        val shared = owner.shared()
        val editor = user()
        val draft = editor.run { widgetDefinitionService.openDraft(shared.id) }
        owner.run {
            assertNull(widgetDefinitionService.findDefinition(draft.id))
            assertNull(widgetDefinitionService.findDraftOf(shared.id))
            assertFailsWith<WidgetDefinitionDraftAlreadyOpenException> {
                widgetDefinitionService.openDraft(shared.id)
            }
        }
        // Dropping the draft frees the definition
        editor.run { widgetDefinitionService.delete(draft.id) }
        owner.run {
            assertNotNull(widgetDefinitionService.openDraft(shared.id))
        }
    }

    @Test
    fun `A shared definition is not edited without the dashboard sharing`() {
        val shared = user().shared()
        withoutSharingForAll {
            user().run {
                assertEquals(
                    WidgetDefinitionAuthorizations.NONE,
                    widgetDefinitionService.getAuthorizations(shared)
                )
                assertFailsWith<AccessDeniedException> {
                    widgetDefinitionService.openDraft(shared.id)
                }
            }
        }
    }

    @Test
    fun `Authorizations on one's own definitions`() {
        val author = user()
        val draft = author.run { widgetDefinitionService.createDraft(content()) }
        val private = author.published()
        val shared = author.shared()
        author.run {
            assertEquals(
                WidgetDefinitionAuthorizations(edit = true, share = false, delete = true),
                widgetDefinitionService.getAuthorizations(draft)
            )
            assertEquals(
                WidgetDefinitionAuthorizations(edit = true, share = true, delete = true),
                widgetDefinitionService.getAuthorizations(private)
            )
            assertEquals(
                WidgetDefinitionAuthorizations(edit = true, share = false, delete = true),
                widgetDefinitionService.getAuthorizations(shared)
            )
        }
    }

    @Test
    fun `The owner deletes a private definition, and the draft opened on it goes with it`() {
        val author = user()
        val published = author.published()
        author.run {
            val draft = widgetDefinitionService.openDraft(published.id)
            widgetDefinitionService.delete(published.id)
            assertNull(widgetDefinitionService.findDefinition(published.id))
            assertNull(widgetDefinitionService.findDefinition(draft.id))
        }
    }

    @Test
    fun `The owner deletes a shared definition`() {
        val owner = user()
        val shared = owner.shared()
        owner.run {
            widgetDefinitionService.delete(shared.id)
            assertNull(widgetDefinitionService.findDefinition(shared.id))
        }
    }

    @Test
    fun `Another user does not delete a shared definition`() {
        val shared = user().shared()
        user().run {
            assertFailsWith<AccessDeniedException> {
                widgetDefinitionService.delete(shared.id)
            }
            assertNotNull(widgetDefinitionService.findDefinition(shared.id))
        }
    }

    @Test
    fun `Whoever manages all dashboards deletes the shared definition of somebody else`() {
        val shared = user().shared()
        asAccountWithGlobalRole(Roles.GLOBAL_ADMINISTRATOR) {
            assertEquals(
                WidgetDefinitionAuthorizations(edit = true, share = false, delete = true),
                widgetDefinitionService.getAuthorizations(shared)
            )
            widgetDefinitionService.delete(shared.id)
            assertNull(widgetDefinitionService.findDefinition(shared.id))
        }
    }

    @Test
    fun `A name is unique among the definitions the user sees when publishing`() {
        val name = uid("wd_")
        val author = user()
        author.published(name)
        // Same name as one's own private definition
        author.run {
            val draft = widgetDefinitionService.createDraft(content(name))
            assertFailsWith<WidgetDefinitionNameAlreadyExistsException> {
                widgetDefinitionService.publish(draft.id)
            }
            // Still a draft, and publishable under another name
            widgetDefinitionService.saveDraft(draft.id, content(uid("wd_")))
            assertEquals(WidgetDefinitionState.PUBLISHED, widgetDefinitionService.publish(draft.id).state)
        }
        // The private definition of somebody else is not seen, and its name is free
        user().run {
            val draft = widgetDefinitionService.createDraft(content(name))
            assertEquals(name, widgetDefinitionService.publish(draft.id).name)
        }
    }

    @Test
    fun `A name is unique among the shared definitions when publishing`() {
        val name = uid("wd_")
        user().shared(name)
        user().run {
            val draft = widgetDefinitionService.createDraft(content(name))
            assertFailsWith<WidgetDefinitionNameAlreadyExistsException> {
                widgetDefinitionService.publish(draft.id)
            }
        }
    }

    @Test
    fun `A name is unique among the definitions the user sees when sharing`() {
        val name = uid("wd_")
        val first = user()
        val second = user()
        // Two private definitions with the same name, for two users
        val firstDefinition = first.published(name)
        val secondDefinition = second.published(name)
        first.run { widgetDefinitionService.share(firstDefinition.id) }
        second.run {
            assertFailsWith<WidgetDefinitionNameAlreadyExistsException> {
                widgetDefinitionService.share(secondDefinition.id)
            }
            assertEquals(
                WidgetDefinitionScope.PRIVATE,
                widgetDefinitionService.getDefinition(secondDefinition.id).scope
            )
        }
    }

    @Test
    fun `A draft opened on a definition is published under the name of that definition`() {
        val author = user()
        val published = author.published()
        author.run {
            val draft = widgetDefinitionService.openDraft(published.id)
            assertEquals(published.name, widgetDefinitionService.publish(draft.id).name)
        }
    }

    @Test
    fun `A draft opened on a definition is not renamed to the name of another definition`() {
        val author = user()
        val published = author.published()
        val other = author.published()
        author.run {
            val draft = widgetDefinitionService.openDraft(published.id)
            widgetDefinitionService.saveDraft(draft.id, draft.content.copy(name = other.name))
            assertFailsWith<WidgetDefinitionNameAlreadyExistsException> {
                widgetDefinitionService.publish(draft.id)
            }
            // Nothing changed
            assertEquals(published, widgetDefinitionService.getDefinition(published.id))
            assertNotNull(widgetDefinitionService.findDefinition(draft.id))
        }
    }

    @Test
    fun `A draft without a name is not published`() {
        user().run {
            val draft = widgetDefinitionService.createDraft(content(name = ""))
            val refusal = assertFailsWith<WidgetDefinitionInvalidException> {
                widgetDefinitionService.publish(draft.id)
            }
            assertEquals(
                listOf(WidgetDefinitionProblemCode.NAME_REQUIRED to "/name"),
                refusal.problems.map { it.code to it.location }
            )
        }
    }

    /**
     * A view naming a block which does not exist, and without its version.
     */
    private fun invalidContent(name: String = uid("wd_")) = content(name).copy(
        view = mapOf("blocks" to listOf(mapOf("type" to "Nope"))).asJson(),
    )

    @Test
    fun `A draft with problems is not published, and all its problems are returned`() {
        user().run {
            val draft = widgetDefinitionService.createDraft(invalidContent(name = ""))
            val refusal = assertFailsWith<WidgetDefinitionInvalidException> {
                widgetDefinitionService.publish(draft.id)
            }
            assertEquals(
                setOf(
                    WidgetDefinitionProblemCode.NAME_REQUIRED to "/name",
                    WidgetDefinitionProblemCode.VIEW_INVALID to "/view",
                    WidgetDefinitionProblemCode.VIEW_UNKNOWN_BLOCK to "/view/blocks/0/type",
                ),
                refusal.problems.map { it.code to it.location }.toSet()
            )
            // In the order the content is written
            assertEquals("/name", refusal.problems.first().location)
            // Still a draft
            assertEquals(WidgetDefinitionState.DRAFT, widgetDefinitionService.getDefinition(draft.id).state)
        }
    }

    @Test
    fun `A draft with problems is not published over its definition, which is left untouched`() {
        val author = user()
        val published = author.published()
        author.run {
            val draft = widgetDefinitionService.openDraft(published.id)
            widgetDefinitionService.saveDraft(draft.id, invalidContent(name = published.name))
            assertFailsWith<WidgetDefinitionInvalidException> {
                widgetDefinitionService.publish(draft.id)
            }
            assertEquals(published, widgetDefinitionService.getDefinition(published.id))
            assertNotNull(widgetDefinitionService.findDefinition(draft.id), "The draft is kept")
            // Once fixed, it is published
            widgetDefinitionService.saveDraft(draft.id, content(name = published.name))
            assertEquals(published.id, widgetDefinitionService.publish(draft.id).id)
        }
    }

    @Test
    fun `A draft with problems is saved all the same`() {
        user().run {
            val draft = widgetDefinitionService.createDraft(content())
            val saved = widgetDefinitionService.saveDraft(draft.id, invalidContent())
            assertEquals(saved, widgetDefinitionService.getDefinition(draft.id))
        }
    }

    @Test
    fun `A content is validated without being saved`() {
        assertEquals(emptyList(), widgetDefinitionValidationService.validate(content()))
        assertEquals(
            setOf(
                WidgetDefinitionProblemCode.VIEW_INVALID to "/view",
                WidgetDefinitionProblemCode.VIEW_UNKNOWN_BLOCK to "/view/blocks/0/type",
            ),
            widgetDefinitionValidationService.validate(invalidContent()).map { it.code to it.location }.toSet()
        )
    }

    @Test
    fun `The listeners are told that a new draft ends when it is published`() {
        user().run {
            val draft = widgetDefinitionService.createDraft(content())
            assertNull(draftListener.ended[draft.id])
            widgetDefinitionService.publish(draft.id)
            assertEquals(draft, draftListener.ended[draft.id])
        }
    }

    @Test
    fun `The listeners are told that a draft opened on a definition ends when it is published`() {
        val author = user()
        val published = author.published()
        author.run {
            val draft = widgetDefinitionService.openDraft(published.id)
            widgetDefinitionService.publish(draft.id)
            assertEquals(draft, draftListener.ended[draft.id])
        }
    }

    @Test
    fun `The listeners are not told of a draft whose publication is refused`() {
        user().run {
            val draft = widgetDefinitionService.createDraft(invalidContent())
            assertFailsWith<WidgetDefinitionInvalidException> {
                widgetDefinitionService.publish(draft.id)
            }
            assertNull(draftListener.ended[draft.id])
        }
    }

    @Test
    fun `The listeners are told that a draft ends when it is deleted`() {
        user().run {
            val draft = widgetDefinitionService.createDraft(content())
            widgetDefinitionService.delete(draft.id)
            assertEquals(draft, draftListener.ended[draft.id])
        }
    }

    @Test
    fun `The listeners are told that a draft ends when its definition is deleted`() {
        val author = user()
        val published = author.published()
        author.run {
            val draft = widgetDefinitionService.openDraft(published.id)
            widgetDefinitionService.delete(published.id)
            assertEquals(draft, draftListener.ended[draft.id])
        }
    }

}
