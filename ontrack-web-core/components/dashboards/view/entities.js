/**
 * An entity a block was given through a binding: an object of the result of the query, which a
 * block never trusts. It is an entity only with its `id` - what a link and an image are built
 * from; anything else - no value, a text, an array, an object queried without its `id` - is none.
 *
 * @param {any} value What the binding leads to
 * @returns {object|undefined} The entity, or `undefined`
 */
export const entityWithId = (value) =>
    value !== null && typeof value === 'object' && !Array.isArray(value)
    && value.id !== undefined && value.id !== null
        ? value
        : undefined
