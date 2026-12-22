import {computeDatasets, isBinding, isBlock, resolveBinding} from "@components/dashboards/view/bindings";

/**
 * What the Blocks tab of the designer does to a view: reading and changing it at a path, its
 * outline, and what a binding of one of its nodes reads. Everything here is pure, and nothing
 * changes the view it is given.
 *
 * A **path** is the list of keys and indexes leading to a node of the view, as in
 * `["blocks", 1, "options", "columns", 0, "cell"]`. A change keeps the order of the keys of every
 * object - the view is written back as JSON, and must read as it was written - a new key going at
 * the end of its object.
 */

const isObject = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

/**
 * Value at a path, `undefined` for none.
 */
export const getIn = (value, path) => {
    let current = value
    for (const key of path) {
        if (current === null || typeof current !== 'object') return undefined
        current = current[key]
    }
    return current
}

/**
 * A copy of the value with another value at a path. The objects and arrays on the way are copied,
 * keeping the order of their keys; what is missing on the way is created.
 */
export const setIn = (value, path, newValue) => {
    if (path.length === 0) return newValue
    const [key, ...rest] = path
    if (Array.isArray(value)) {
        const copy = [...value]
        copy[key] = setIn(value[key], rest, newValue)
        return copy
    }
    const base = isObject(value) ? value : (typeof key === 'number' ? [] : {})
    if (Array.isArray(base)) {
        const copy = [...base]
        copy[key] = setIn(undefined, rest, newValue)
        return copy
    }
    return {...base, [key]: setIn(base[key], rest, newValue)}
}

/**
 * A copy of the value without what is at a path: a key of an object, or an item of an array.
 */
export const removeIn = (value, path) => {
    if (path.length === 0) return undefined
    const parentPath = path.slice(0, -1)
    const key = path[path.length - 1]
    const parent = getIn(value, parentPath)
    if (Array.isArray(parent)) {
        return setIn(value, parentPath, parent.filter((_, index) => index !== key))
    } else if (isObject(parent)) {
        const copy = {}
        Object.keys(parent).filter(it => it !== key).forEach(it => {
            copy[it] = parent[it]
        })
        return setIn(value, parentPath, copy)
    }
    return value
}

/**
 * A copy of the value where the item `index` of the array at `listPath` is moved by `delta`. The
 * value itself when the item would leave the array.
 */
export const moveIn = (value, listPath, index, delta) => {
    const list = getIn(value, listPath)
    const target = index + delta
    if (!Array.isArray(list) || target < 0 || target >= list.length || index < 0 || index >= list.length) {
        return value
    }
    const copy = [...list]
    const [item] = copy.splice(index, 1)
    copy.splice(target, 0, item)
    return setIn(value, listPath, copy)
}

/**
 * A copy of an object where a key takes another name, at the same place.
 */
export const renameKey = (object, from, to) => {
    const copy = {}
    Object.keys(object).forEach(key => {
        copy[key === from ? to : key] = object[key]
    })
    return copy
}

/**
 * A copy of the view with a new dataset, at the end, under a name which is not taken.
 */
export const addDataset = (view) => {
    const datasets = isObject(view?.datasets) ? view.datasets : {}
    let index = 1
    while (Object.prototype.hasOwnProperty.call(datasets, `dataset${index}`)) index++
    return setIn(view, ["datasets"], {...datasets, [`dataset${index}`]: {"$path": ""}})
}

/**
 * A copy of the view where a dataset takes another name, at the same place. The view itself when
 * the name is the same, empty, or taken. What reads the dataset is not changed.
 */
export const renameDataset = (view, from, to) => {
    const datasets = view?.datasets
    if (!isObject(datasets) || !to || from === to || Object.prototype.hasOwnProperty.call(datasets, to)) {
        return view
    }
    return setIn(view, ["datasets"], renameKey(datasets, from, to))
}

const SOURCES = ["$path", "$data", "$item", "$var"]

/**
 * What the outline shows of a binding: its last transform, or its source.
 */
export const bindingKind = (binding) => {
    const transforms = Array.isArray(binding?.transforms) ? binding.transforms : []
    if (transforms.length > 0 && typeof transforms[transforms.length - 1]?.type === 'string') {
        return transforms[transforms.length - 1].type
    }
    return SOURCES.find(source => isObject(binding) && Object.prototype.hasOwnProperty.call(binding, source)) ?? ""
}

const blockLabel = (block) =>
    typeof block.options?.title === 'string' && block.options.title !== ''
        ? block.options.title
        : block.type

/**
 * The blocks of a list of blocks and, under each of them, the blocks its options hold.
 */
const outlineBlocks = (blocks, listPath, depth, nodes) => {
    blocks.forEach((block, index) => {
        if (!isBlock(block)) return
        outlineBlock(block, [...listPath, index], depth, {path: listPath, index, length: blocks.length}, nodes)
    })
}

const outlineBlock = (block, path, depth, list, nodes, label) => {
    nodes.push({path, type: block.type, label: label ?? blockLabel(block), depth, list})
    const options = isObject(block.options) ? block.options : {}
    Object.keys(options).forEach(name => {
        const value = options[name]
        const optionPath = [...path, "options", name]
        if (isBlock(value)) {
            outlineBlock(value, optionPath, depth + 1, null, nodes)
        } else if (Array.isArray(value) && value.length > 0 && value.every(isBlock)) {
            outlineBlocks(value, optionPath, depth + 1, nodes)
        } else if (Array.isArray(value)) {
            // A list of objects - the columns of a table - holding blocks
            value.forEach((object, objectIndex) => {
                if (!isObject(object) || isBlock(object)) return
                Object.keys(object).forEach(key => {
                    if (isBlock(object[key])) {
                        const title = typeof object.title === 'string' && object.title !== '' ? object.title : undefined
                        outlineBlock(object[key], [...optionPath, objectIndex, key], depth + 1, null, nodes, title)
                    }
                })
            })
        }
    })
}

/**
 * The outline of a view.
 *
 * @return `{datasets, blocks}`: each dataset as `{name, path, kind}`, and each block - nested ones
 * included, right after the block holding them - as `{path, type, label, depth, list}`, `list`
 * being `{path, index, length}` for a block of a list of blocks, which can be moved and removed,
 * and `null` for a block held by an option of its own.
 */
export const outlineOf = (view) => {
    if (!isObject(view)) return {datasets: [], blocks: []}
    const datasets = isObject(view.datasets)
        ? Object.keys(view.datasets).map(name => ({
            name,
            path: ["datasets", name],
            kind: bindingKind(view.datasets[name]),
        }))
        : []
    const blocks = []
    if (Array.isArray(view.blocks)) {
        outlineBlocks(view.blocks, ["blocks"], 0, blocks)
    }
    return {datasets, blocks}
}

const firstItem = (value) => Array.isArray(value) ? value[0] : undefined

/**
 * What the bindings of a node of the view read, for the preview: the result of the query, the
 * variables, the datasets - for a dataset, the ones above it only - and the current item, which is
 * the **first** item of the closest repeat, or of the rows or items of the block holding the node.
 *
 * @param view The view
 * @param path Path of the node: a dataset, or a block
 * @param data The result of the query in the preview
 * @param variables The sample values of the variables
 * @param inRows For an option of the block which is read in each of its rows or lines - the tone
 * of a List, of the columns of a Table - the current item is the first item of the block's own
 * array
 * @return A scope for `resolveBinding`: `{data, item, datasets, variables}`
 */
export const scopeAt = (view, path, {data, variables}, {inRows = false} = {}) => {
    const allDatasets = isObject(view?.datasets) ? view.datasets : {}
    if (path[0] === "datasets") {
        const above = {}
        for (const name of Object.keys(allDatasets)) {
            if (name === path[1]) break
            above[name] = allDatasets[name]
        }
        return {data, item: undefined, datasets: computeDatasets(above, data, variables), variables}
    }
    const datasets = computeDatasets(allDatasets, data, variables)
    let item = undefined
    let current = view
    for (let index = 0; index <= path.length; index++) {
        if (isBlock(current)) {
            const scope = {data, item, datasets, variables}
            if (isBinding(current.repeat)) {
                item = firstItem(resolveBinding(current.repeat, scope))
            }
            // A node under this block, or an option read in its rows: the current item is the one of its rows
            if (index < path.length || inRows) {
                const options = isObject(current.options) ? current.options : {}
                const array = Object.keys(options)
                    .map(name => options[name])
                    .filter(isBinding)
                    .map(binding => resolveBinding(binding, scope))
                    .find(Array.isArray)
                if (array) item = firstItem(array)
            }
        }
        if (index < path.length) {
            current = current?.[path[index]]
        }
    }
    return {data, item, datasets, variables}
}

/**
 * A path, once the item `index` of the list at `listPath` was moved by `delta`: a path in that
 * item follows it, a path in the item it took the place of takes its former place.
 */
export const movedPath = (path, listPath, index, delta) => {
    const inList = path.length > listPath.length && listPath.every((key, i) => path[i] === key)
    if (!inList) return path
    const at = path[listPath.length]
    const replaced = at === index ? index + delta : at === index + delta ? index : at
    return [...listPath, replaced, ...path.slice(listPath.length + 1)]
}

const MAX_SHORT = 100

/**
 * A value, shortened for the form: `null` for no value, an array saying how many items it has.
 */
export const shortValue = (value) => {
    if (value === undefined) return null
    let text
    try {
        text = JSON.stringify(value)
    } catch (_) {
        text = String(value)
    }
    if (text === undefined) return null
    const prefix = Array.isArray(value) ? `[${value.length} item${value.length === 1 ? "" : "s"}] ` : ""
    const room = MAX_SHORT - prefix.length
    return prefix + (text.length > room ? `${text.substring(0, room - 1)}…` : text)
}
