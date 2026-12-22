/**
 * The tree of a value, by JSON Pointer: what the pointer picker of the Blocks tab shows of the
 * result of the query in the preview. Pure.
 */

const DEFAULT_LIMITS = {depth: 6, items: 3, keys: 50}

const escapeToken = (token) => String(token).replace(/~/g, "~0").replace(/\//g, "~1")

/**
 * What a node says of its value: its length for an array, its fields for an object, the value
 * itself, shortened, for anything else.
 */
const summary = (value) => {
    if (Array.isArray(value)) return `[${value.length}]`
    if (value !== null && typeof value === 'object') {
        const keys = Object.keys(value)
        const text = keys.slice(0, 4).join(", ") + (keys.length > 4 ? ", …" : "")
        return `{${text}}`
    }
    const text = JSON.stringify(value) ?? ""
    return text.length > 40 ? `${text.substring(0, 39)}…` : text
}

const children = (value, pointer, depth, limits) => {
    if (depth >= limits.depth || value === null || typeof value !== 'object') return undefined
    const entries = Array.isArray(value)
        ? value.slice(0, limits.items).map((item, index) => [index, item])
        : Object.keys(value).slice(0, limits.keys).map(key => [key, value[key]])
    if (entries.length === 0) return undefined
    return entries.map(([token, item]) => {
        const key = `${pointer}/${escapeToken(token)}`
        return {
            key,
            name: String(token),
            summary: summary(item),
            children: children(item, key, depth + 1, limits),
        }
    })
}

/**
 * The nodes of a value: `{key, name, summary, children}`, `key` being the pointer of the node. An
 * array shows its first items only.
 *
 * @param value What the pointers are read in
 * @param limits `{depth, items, keys}`: how deep the tree goes, how many items of an array and
 * how many fields of an object it shows
 */
export const pointerTree = (value, limits = DEFAULT_LIMITS) => children(value, "", 0, {...DEFAULT_LIMITS, ...limits}) ?? []
