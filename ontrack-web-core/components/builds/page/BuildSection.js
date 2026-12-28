import {useState} from "react";
import {Skeleton, Typography} from "antd";
import {FaChevronDown, FaChevronRight} from "react-icons/fa";

/**
 * A section of the build page (#2307): a titled block of the main column, with an optional count
 * and actions in its head, and a body which can be collapsed.
 *
 * The section publishes its `id` both as its DOM `id` and as its `data-testid`, as the grid cells
 * did before it, so that a test can address it and check its title.
 *
 * @param id Identifier of the section, also its test ID
 * @param title Title of the section
 * @param count Optional count shown next to the title (a number, or a short text)
 * @param extra Optional actions, on the right of the head
 * @param collapsible `false` for a section which must always stay open, like *Promotions*
 * @param defaultCollapsed `true` for a section starting collapsed
 * @param loading `true` while the content of the section is loading
 * @param padding `false` for a body without padding, like a table
 */
export default function BuildSection({
                                         id,
                                         title,
                                         count,
                                         extra,
                                         collapsible = true,
                                         defaultCollapsed = false,
                                         loading = false,
                                         padding = true,
                                         children,
                                     }) {

    const [collapsed, setCollapsed] = useState(collapsible && defaultCollapsed)

    const bodyId = `${id}-body`

    const heading = (
        <span className="ot-build-section-title">
            <Typography.Text strong>{title}</Typography.Text>
            {
                count !== undefined && count !== null &&
                <span className="ot-build-section-count" data-testid={`${id}-count`}>{count}</span>
            }
        </span>
    )

    return (
        <section id={id} data-testid={id} className="ot-build-section" aria-busy={loading}>
            <header className="ot-build-section-head">
                {
                    collapsible ?
                        <button
                            type="button"
                            className="ot-build-section-toggle"
                            aria-expanded={!collapsed}
                            aria-controls={bodyId}
                            onClick={() => setCollapsed(!collapsed)}
                            data-testid={`${id}-toggle`}
                        >
                            {collapsed ? <FaChevronRight aria-hidden="true"/> : <FaChevronDown aria-hidden="true"/>}
                            {heading}
                        </button> :
                        <h2 className="ot-build-section-heading">{heading}</h2>
                }
                {
                    extra && !collapsed &&
                    <div className="ot-build-section-extra">{extra}</div>
                }
            </header>
            {
                !collapsed &&
                <div
                    id={bodyId}
                    className={padding ? "ot-build-section-body ot-build-section-body-padded" : "ot-build-section-body"}
                >
                    <Skeleton active loading={loading}>
                        {children}
                    </Skeleton>
                </div>
            }
        </section>
    )
}
