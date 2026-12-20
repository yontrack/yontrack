package net.nemerosa.ontrack.model.dashboards

import com.fasterxml.jackson.annotation.JsonIgnore
import tools.jackson.databind.JsonNode
import java.util.UUID

/**
 * A _widget definition_ is a named, user-authored description of a widget: a GraphQL query, the
 * variables it declares and a view.
 *
 * It is a [draft][WidgetDefinitionState.DRAFT] or [published][WidgetDefinitionState.PUBLISHED], and
 * [private][WidgetDefinitionScope.PRIVATE] or [shared][WidgetDefinitionScope.SHARED]. A draft is
 * always private to its author.
 *
 * Nothing here checks the content: the query is some text and the view some JSON.
 *
 * @property id Unique ID of the definition (a UUID)
 * @property name Display name of the definition
 * @property description Description of the definition
 * @property scope Private or shared
 * @property state Draft or published
 * @property owner ID of the account owning the definition - for a draft, its author
 * @property query GraphQL query
 * @property variables Variables declared by the definition
 * @property view How the result of the query is displayed (opaque here)
 * @property draftOf For a draft opened on a published definition, the ID of that definition
 */
data class WidgetDefinition(
    val id: String,
    val name: String,
    val description: String,
    val scope: WidgetDefinitionScope,
    val state: WidgetDefinitionState,
    val owner: Int,
    val query: String,
    val variables: List<WidgetDefinitionVariable>,
    val view: JsonNode,
    val draftOf: String? = null,
) {

    /**
     * What the author of the definition writes.
     */
    @get:JsonIgnore
    val content: WidgetDefinitionContent
        get() = WidgetDefinitionContent(
            name = name,
            description = description,
            query = query,
            variables = variables,
            view = view,
        )

    /**
     * A published and shared definition is seen by everybody. A private one, and any draft, is seen
     * by its owner only.
     *
     * @param accountId ID of the account looking at the definition, `null` when there is none
     */
    fun isVisibleBy(accountId: Int?): Boolean =
        (state == WidgetDefinitionState.PUBLISHED && scope == WidgetDefinitionScope.SHARED) ||
                (accountId != null && accountId == owner)

    /**
     * Saving a draft: a plain overwrite of its content.
     */
    fun withContent(content: WidgetDefinitionContent): WidgetDefinition {
        checkDraft()
        return copy(
            name = content.name,
            description = content.description,
            query = content.query,
            variables = content.variables,
            view = content.view,
        )
    }

    /**
     * Publishing a new draft: it becomes a published definition, private to its author, under
     * the same ID.
     *
     * A draft opened on a published definition is published with [publishOver].
     */
    fun publish(): WidgetDefinition {
        checkDraft()
        check(draftOf == null) { "The draft $id was opened on the definition $draftOf and must be published over it." }
        checkName()
        return copy(state = WidgetDefinitionState.PUBLISHED)
    }

    /**
     * Publishing a draft opened on a [published] definition: the content of that definition is
     * replaced, and it keeps its ID, its owner and its scope.
     *
     * @return The published definition with its new content
     */
    fun publishOver(published: WidgetDefinition): WidgetDefinition {
        checkDraft()
        published.checkPublished()
        check(draftOf == published.id) { "The draft $id was not opened on the definition ${published.id}." }
        checkName()
        return published.copy(
            name = name,
            description = description,
            query = query,
            variables = variables,
            view = view,
        )
    }

    /**
     * Editing a published definition: a draft is opened beside it, with the same content, and this
     * definition is left untouched.
     *
     * @param id ID of the draft
     * @param owner ID of the account of the author of the draft
     */
    fun openDraft(id: String, owner: Int): WidgetDefinition {
        checkPublished()
        return copy(
            id = id,
            scope = WidgetDefinitionScope.PRIVATE,
            state = WidgetDefinitionState.DRAFT,
            owner = owner,
            draftOf = this.id,
        )
    }

    /**
     * Sharing a private published definition with every user.
     */
    fun share(): WidgetDefinition {
        checkPublished()
        if (scope == WidgetDefinitionScope.SHARED) {
            throw WidgetDefinitionAlreadySharedException(this)
        }
        return copy(scope = WidgetDefinitionScope.SHARED)
    }

    /**
     * Importing a content over this published definition: its content is replaced and it is shared,
     * keeping its ID and its owner. The draft opened on it, if any, is not touched.
     */
    fun importShared(content: WidgetDefinitionContent): WidgetDefinition {
        checkPublished()
        return copy(
            name = content.name,
            description = content.description,
            scope = WidgetDefinitionScope.SHARED,
            query = content.query,
            variables = content.variables,
            view = content.view,
        )
    }

    private fun checkDraft() {
        if (state != WidgetDefinitionState.DRAFT) {
            throw WidgetDefinitionNotDraftException(this)
        }
    }

    private fun checkPublished() {
        if (state != WidgetDefinitionState.PUBLISHED) {
            throw WidgetDefinitionNotPublishedException(this)
        }
    }

    private fun checkName() {
        if (name.isBlank()) {
            throw WidgetDefinitionNameRequiredException()
        }
    }

    companion object {

        /**
         * A new definition starts as a draft, private to its author.
         */
        fun draft(id: String, owner: Int, content: WidgetDefinitionContent) = WidgetDefinition(
            id = id,
            name = content.name,
            description = content.description,
            scope = WidgetDefinitionScope.PRIVATE,
            state = WidgetDefinitionState.DRAFT,
            owner = owner,
            query = content.query,
            variables = content.variables,
            view = content.view,
            draftOf = null,
        )

        /**
         * An imported definition is published and shared at once.
         */
        fun imported(id: String, owner: Int, content: WidgetDefinitionContent) = WidgetDefinition(
            id = id,
            name = content.name,
            description = content.description,
            scope = WidgetDefinitionScope.SHARED,
            state = WidgetDefinitionState.PUBLISHED,
            owner = owner,
            query = content.query,
            variables = content.variables,
            view = content.view,
            draftOf = null,
        )

        /**
         * The ID given to an imported definition: the same for the same name, on any instance.
         */
        fun importedId(name: String): String =
            UUID.nameUUIDFromBytes("widget-definition:$name".toByteArray(Charsets.UTF_8)).toString()
    }
}
