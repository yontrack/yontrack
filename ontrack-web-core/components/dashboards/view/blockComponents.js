import {lazy} from "react";
import {importDynamic} from "@components/common/Dynamic";
import UnknownBlock from "@components/dashboards/view/UnknownBlock";

/**
 * A key is a path of plain names: `Stat`, `extension/github/Workflow`. Anything else - `..`
 * above all - never reaches the import.
 */
const BLOCK_KEY = /^[A-Za-z0-9_-]+(\/[A-Za-z0-9_-]+)*$/

/**
 * Path of the component of a block, under `components/`.
 */
export const blockPath = (type) => `framework/widget-block/${type}/Block`

const components = new Map()

/**
 * Component of a block, loaded from its key the way `Dynamic` loads a widget, and kept: a block
 * repeated over a hundred rows is loaded once, and suspends once.
 *
 * @param type Key of the block: the `type` of a block in a view
 * @returns A component taking the resolved `options` of the block; it displays the placeholder
 * of an unknown block when nothing is found for the key. `null` when the key is not one.
 */
export function blockComponent(type) {
    if (typeof type !== 'string' || !BLOCK_KEY.test(type)) return null
    let component = components.get(type)
    if (!component) {
        component = lazy(() => importDynamic(blockPath(type)).catch(error => {
            console.warn(`No component for the block ${type}`, error)
            // Not kept: the next view using this key tries again
            components.delete(type)
            return {
                default: function MissingBlock() {
                    return <UnknownBlock type={type}/>
                },
            }
        }))
        components.set(type, component)
    }
    return component
}
