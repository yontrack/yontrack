import {
    aggregationSpecs,
    blockOptionSpecs,
    blockTypes,
    conditionSpecs,
    formatterSpecs,
    tones,
    transformSpecs,
} from "@components/dashboards/designer/blocks/viewSchemaModel";

/**
 * What helps the author write the JSON of a view in the *View* tab: the line of a location, for
 * the problems of the server, and the words the schema of the views allows, for the completion.
 * Pure.
 */

class NotJson extends Error {
}

const escapeToken = (token) => String(token).replace(/~/g, "~0").replace(/\//g, "~1")

/**
 * The line of each node of a JSON text, by JSON Pointer: the line of its key for a field, of its
 * value for an item of an array. `null` when the text is not JSON.
 */
const pointerLines = (text) => {
    const lines = new Map()
    let index = 0
    let line = 1

    const fail = () => {
        throw new NotJson()
    }
    const skip = () => {
        while (index < text.length && /\s/.test(text[index])) {
            if (text[index] === '\n') line++
            index++
        }
    }
    const record = (pointer) => {
        if (!lines.has(pointer)) lines.set(pointer, line)
    }
    const readString = () => {
        if (text[index] !== '"') fail()
        const start = index
        index++
        while (index < text.length && text[index] !== '"') {
            if (text[index] === '\\') index++
            if (text[index] === '\n') fail()
            index++
        }
        if (index >= text.length) fail()
        index++
        return JSON.parse(text.substring(start, index))
    }
    const readValue = (pointer) => {
        skip()
        record(pointer)
        const c = text[index]
        if (c === '{') {
            index++
            skip()
            if (text[index] === '}') {
                index++
                return
            }
            for (; ;) {
                skip()
                const keyLine = line
                const key = readString()
                const child = `${pointer}/${escapeToken(key)}`
                if (!lines.has(child)) lines.set(child, keyLine)
                skip()
                if (text[index] !== ':') fail()
                index++
                readValue(child)
                skip()
                if (text[index] === ',') {
                    index++
                } else if (text[index] === '}') {
                    index++
                    return
                } else {
                    fail()
                }
            }
        } else if (c === '[') {
            index++
            skip()
            if (text[index] === ']') {
                index++
                return
            }
            for (let item = 0; ; item++) {
                readValue(`${pointer}/${item}`)
                skip()
                if (text[index] === ',') {
                    index++
                } else if (text[index] === ']') {
                    index++
                    return
                } else {
                    fail()
                }
            }
        } else if (c === '"') {
            readString()
        } else {
            const match = /^(-?\d+(\.\d+)?([eE][+-]?\d+)?|true|false|null)/.exec(text.substring(index))
            if (!match) fail()
            index += match[0].length
        }
    }

    try {
        readValue("")
        skip()
        if (index < text.length) fail()
        return lines
    } catch (error) {
        if (error instanceof NotJson || error instanceof SyntaxError) return null
        throw error
    }
}

/**
 * The line (from 1) of the node a JSON Pointer leads to in a JSON text - or of the closest node
 * above it which exists. `null` when the text is not JSON.
 */
export const lineOfPointer = (text, pointer) =>
    lineIn(typeof text === 'string' ? pointerLines(text) : null, pointer)

const lineIn = (lines, pointer) => {
    if (!lines) return null
    let current = pointer ?? ""
    for (; ;) {
        if (lines.has(current)) return lines.get(current)
        if (current === "") return 1
        current = current.substring(0, current.lastIndexOf('/'))
    }
}

/**
 * The problems of the view with the line they are at, for the gutter of the *View* tab: each one
 * at the line its `location` - `/view` followed by a JSON Pointer in the view - leads to, the
 * first one when the text is not JSON.
 */
export const viewProblemLines = (problems, text) => {
    if (!problems || problems.length === 0) return []
    // The text is read once for all the problems
    const lines = typeof text === 'string' ? pointerLines(text) : null
    return problems.map(problem => {
        const location = problem.location ?? ""
        const pointer = location.startsWith("/view") ? location.substring("/view".length) : ""
        return {...problem, line: lineIn(lines, pointer) ?? 1, column: 1}
    })
}

const BINDING_KEYS = ["$path", "$data", "$item", "$var", "transforms", "format"]

const BLOCK_KEYS = ["type", "options", "repeat"]

/**
 * The words the schema of the views allows, for the completion of the *View* tab:
 * `{value, meta}`, `meta` saying what the word is - `view`, `binding`, `block`, `option`,
 * `transform`, `formatter`, `aggregation`, `argument`, `tone` or `operator`.
 */
export const viewCompletions = (schema) => {
    const result = []
    const seen = new Set()
    const add = (meta, values) => values.forEach(value => {
        if (typeof value !== 'string' || seen.has(`${meta}:${value}`)) return
        seen.add(`${meta}:${value}`)
        result.push({value, meta})
    })
    add("view", [...Object.keys(schema?.properties ?? {}), ...BLOCK_KEYS])
    add("binding", BINDING_KEYS)
    const blocks = blockTypes(schema)
    add("block", blocks.map(it => it.key))
    const optionNames = (specs) => specs.flatMap(spec => [spec.name, ...optionNames(spec.items ?? [])])
    add("option", blocks.flatMap(block => optionNames(blockOptionSpecs(schema, block.key))))
    const transforms = transformSpecs(schema)
    const formatters = formatterSpecs(schema)
    const aggregations = aggregationSpecs(schema)
    add("transform", transforms.map(it => it.type))
    add("formatter", formatters.map(it => it.type))
    add("aggregation", aggregations.map(it => it.type))
    const argumentNames = (specs) => specs.flatMap(spec => [spec.name, ...argumentNames(spec.items ?? [])])
    add("argument", [
        ...[...transforms, ...formatters, ...aggregations].flatMap(it => argumentNames(it.args)),
        ...argumentNames(conditionSpecs(schema)),
    ])
    add("tone", tones(schema))
    add("operator", conditionSpecs(schema).find(it => it.name === "op")?.choices ?? [])
    return result
}
