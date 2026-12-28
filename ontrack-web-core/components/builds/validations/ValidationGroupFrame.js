import {useState} from "react";
import {FaChevronDown, FaChevronRight} from "react-icons/fa";

/**
 * Frame of a group of the grouped view of the Validations section (#2307): a head which toggles
 * the group, with its mark, name and count, and a body mounted only while the group is expanded -
 * so that its content is loaded only when someone looks at it.
 *
 * No `overflow: hidden` here nor in its styles: the quick-transition popover of the last rows must
 * never be clipped.
 *
 * @param groupKey Status ID, or `NOT_RUN`
 * @param icon Mark of the group
 * @param name Name of the group
 * @param count Number of items in the group
 * @param defaultCollapsed `true` for a group starting collapsed
 * @param children Content, rendered when expanded
 */
export default function ValidationGroupFrame({groupKey, icon, name, count, defaultCollapsed = false, children}) {

    const [collapsed, setCollapsed] = useState(defaultCollapsed)
    const bodyId = `build-validations-group-${groupKey}-body`

    return (
        <div className="ot-build-vgroup" data-testid={`build-validations-group-${groupKey}`}>
            <button
                type="button"
                className="ot-build-vgroup-head"
                aria-expanded={!collapsed}
                aria-controls={bodyId}
                onClick={() => setCollapsed(!collapsed)}
                data-testid={`build-validations-group-${groupKey}-toggle`}
            >
                {collapsed ? <FaChevronRight aria-hidden="true"/> : <FaChevronDown aria-hidden="true"/>}
                {icon}
                <span className="ot-build-vgroup-name">{name}</span>
                <span className="ot-build-section-count">{count}</span>
            </button>
            {
                !collapsed &&
                <div id={bodyId} className="ot-build-vgroup-body">
                    {children}
                </div>
            }
        </div>
    )
}
