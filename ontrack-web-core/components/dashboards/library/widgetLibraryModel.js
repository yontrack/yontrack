/**
 * What the widget library page shows, out of the widget definitions the current user can see:
 * `widgetDefinitions` returns the published ones and the drafts of the user in one list.
 */

const isDraft = (definition) => definition.state === 'DRAFT'

/**
 * The published definitions the user can see - their own and the shared ones - in the order of
 * the server, which sorts them by name.
 */
export const publishedDefinitions = (definitions) =>
    (definitions ?? []).filter(definition => !isDraft(definition))

/**
 * The drafts of the user, each with its `origin`:
 *
 * - `{kind: 'new'}` - a definition which was never published
 * - `{kind: 'edit', definition}` - a draft opened on a published definition, which is `null` when
 *   it is not among the definitions the user sees any longer
 */
export const libraryDrafts = (definitions) => {
    const all = definitions ?? []
    return all.filter(isDraft).map(draft => ({
        ...draft,
        origin: draft.draftOf
            ? {kind: 'edit', definition: all.find(it => it.id === draft.draftOf) ?? null}
            : {kind: 'new'},
    }))
}

/**
 * Where a draft comes from, as the "My drafts" list says it.
 */
export const draftOrigin = (origin) => {
    if (origin.kind === 'new') {
        return "New definition"
    } else if (origin.definition) {
        return `Changes to "${origin.definition.name}"`
    } else {
        return "Changes to a published definition"
    }
}

/**
 * What the confirmation of a deletion asks: deleting a draft leaves the published definition it
 * was opened on, and deleting a published definition deletes the draft opened on it.
 */
export const deleteConfirmationText = (definition) => {
    if (isDraft(definition)) {
        const question = `Do you really want to delete the "${definition.name}" draft?`
        return definition.draftOf
            ? `${question} The published definition it was opened on is kept as it is.`
            : question
    } else {
        const question = `Do you really want to delete the "${definition.name}" widget definition?`
        return definition.draft
            ? `${question} Your draft opened on it is deleted with it.`
            : question
    }
}
