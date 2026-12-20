package net.nemerosa.ontrack.model.dashboards

/**
 * The library of [widget definitions][WidgetDefinition].
 *
 * The current user sees the shared published definitions, their own private published definitions
 * and their own drafts. Anything else is not found.
 */
interface WidgetDefinitionService {

    /**
     * Lists the definitions the current user can see, sorted by name.
     *
     * @param state Keeps only the definitions in this state
     * @param scope Keeps only the definitions with this scope
     */
    fun findDefinitions(
        state: WidgetDefinitionState? = null,
        scope: WidgetDefinitionScope? = null,
    ): List<WidgetDefinition>

    /**
     * Gets a definition by ID, `null` if it does not exist or if the current user cannot see it.
     */
    fun findDefinition(id: String): WidgetDefinition?

    /**
     * Gets a definition by ID.
     *
     * @throws WidgetDefinitionNotFoundException If it does not exist or if the current user cannot see it
     */
    fun getDefinition(id: String): WidgetDefinition

    /**
     * Finds a published definition by its name, among the ones the current user can see: the
     * shared one if any, their own private one otherwise. A draft is never found.
     */
    fun findPublishedDefinitionByName(name: String): WidgetDefinition?

    /**
     * Imports a definition as a **shared, published** one, found by its name:
     *
     * * the shared definition having this name is updated, whoever owns it
     * * if none, the private definition of the current user having this name is shared and updated
     * * if none, a definition is created, owned by the current user, with an ID derived from its name
     *
     * The content goes through the [WidgetDefinitionValidationService] the way a publication does.
     * Requires [DashboardSharing].
     *
     * @throws DashboardWidgetDefinitionInvalidException If the content has problems
     */
    fun importSharedDefinition(content: WidgetDefinitionContent): WidgetDefinition

    /**
     * Gets the draft that the current user has opened on a published definition, if any.
     *
     * @param id ID of the published definition
     */
    fun findDraftOf(id: String): WidgetDefinition?

    /**
     * Creates a definition: a draft, private to the current user.
     */
    fun createDraft(content: WidgetDefinitionContent): WidgetDefinition

    /**
     * Saves a draft: a plain overwrite, without any check of its content.
     *
     * @param id ID of the draft
     */
    fun saveDraft(id: String, content: WidgetDefinitionContent): WidgetDefinition

    /**
     * Opens a draft on a published definition, which is left untouched. There is one draft per
     * definition: the draft the current user has already opened is returned as it is.
     *
     * @param id ID of the published definition
     * @throws WidgetDefinitionDraftAlreadyOpenException If another user has a draft on this definition
     */
    fun openDraft(id: String): WidgetDefinition

    /**
     * Publishes a draft. A draft opened on a published definition replaces the content of that
     * definition, which keeps its ID, and is removed.
     *
     * Publishing is the validation step: the content of the draft is checked by the
     * [WidgetDefinitionValidationService], and a draft with problems is not published.
     *
     * The [WidgetDefinitionDraftListener]s are told that the draft ends.
     *
     * @param id ID of the draft
     * @return The published definition
     * @throws WidgetDefinitionInvalidException If the content of the draft has problems
     */
    fun publish(id: String): WidgetDefinition

    /**
     * Shares a private published definition with every user. This cannot be undone: there is
     * no way to make a shared definition private again.
     */
    fun share(id: String): WidgetDefinition

    /**
     * Deletes a definition. Deleting a published definition deletes the draft opened on it.
     *
     * A definition in use is not deleted, by anybody: every dashboard having it in a configurable
     * widget counts, the private dashboards of the other users included.
     *
     * The [WidgetDefinitionDraftListener]s are told of the end of the draft deleted, if any.
     *
     * @throws WidgetDefinitionInUseException If at least one dashboard uses the definition
     */
    fun delete(id: String)

    /**
     * Gets what the current user can do with a definition.
     */
    fun getAuthorizations(definition: WidgetDefinition): WidgetDefinitionAuthorizations

    /**
     * Gets who owns a definition, for display: `null` when the account does not exist any longer.
     *
     * Whoever sees a definition sees its owner, whatever their rights on the accounts.
     */
    fun getOwner(definition: WidgetDefinition): WidgetDefinitionOwner?

}
