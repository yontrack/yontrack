import {createContext, useContext, useMemo} from "react";

/**
 * What the bindings of a block read: `data`, the result of the query, and `item`, the current
 * item - `undefined` outside any repeat.
 */
const ViewScopeContext = createContext({data: undefined, item: undefined})

export const useViewScope = () => useContext(ViewScopeContext)

/**
 * Sets the result of the query for a view, outside any item.
 */
export function ViewData({data, children}) {
    const scope = useMemo(() => ({data, item: undefined}), [data])
    return <ViewScopeContext.Provider value={scope}>{children}</ViewScopeContext.Provider>
}

/**
 * Sets the **current item** for the blocks it holds: `$item` reads `value` in them, and no longer
 * the item of any outer repeat.
 *
 * The renderer uses it for a `repeat`, and so does a block which displays an array option item by
 * item - the rows of a table, the items of a list:
 *
 * ```jsx
 * rows.map((row, index) =>
 *     <ViewItem key={index} value={row}>
 *         <ViewBlock block={column.cell}/>
 *     </ViewItem>
 * )
 * ```
 */
export function ViewItem({value, children}) {
    const {data} = useViewScope()
    const scope = useMemo(() => ({data, item: value}), [data, value])
    return <ViewScopeContext.Provider value={scope}>{children}</ViewScopeContext.Provider>
}
