/**
 * JSON Pointer (RFC 6901), for the bindings of a view - see `doc/dev-guide/ui/widget-blocks.md`.
 *
 * Reading is all it does, and it never throws: a pointer leading nowhere gives **no value**
 * (`undefined`), and so does `null`, since a query legitimately returns it.
 */

const ARRAY_INDEX = /^(0|[1-9][0-9]*)$/

/**
 * @param value What the pointer is read in
 * @param pointer `""` for the value itself, or a sequence of `/token`, with `~0` for `~` and `~1`
 * for `/`
 * @returns The value the pointer leads to, or `undefined`
 */
export function readPointer(value, pointer) {
    if (typeof pointer !== 'string') return undefined
    if (pointer !== '' && !pointer.startsWith('/')) return undefined
    let current = value
    if (pointer !== '') {
        const tokens = pointer.substring(1).split('/')
        for (const rawToken of tokens) {
            const token = rawToken.replace(/~1/g, '/').replace(/~0/g, '~')
            if (Array.isArray(current)) {
                if (!ARRAY_INDEX.test(token)) return undefined
                current = current[Number(token)]
            } else if (current !== null && typeof current === 'object') {
                // Only what the object holds itself, never what it inherits
                if (!Object.prototype.hasOwnProperty.call(current, token)) return undefined
                current = current[token]
            } else {
                return undefined
            }
        }
    }
    return current === null ? undefined : current
}
