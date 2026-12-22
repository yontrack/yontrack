import {FaCheckSquare, FaSquare} from "react-icons/fa";
import {Typography} from "antd";

/**
 * Checkbox selecting an element - a build, most of the time - as a boundary of a range.
 *
 * A checkbox for the keyboard and the screen readers too (#2282): focusable, toggled by Space or
 * Enter, its state given by `aria-checked` and its name by `title`. Clicking a build row of the
 * branch page does the same, for the pointer only.
 */
export default function RangeSelector({
                                          id,
                                          idPrefix = 'range',
                                          title,
                                          rangeSelection
                                      }) {

    const selected = !!(rangeSelection && rangeSelection.isSelected && rangeSelection.isSelected(id))

    const onSelect = () => {
        if (rangeSelection && rangeSelection.select) {
            rangeSelection.select(id)
        }
    }

    const onKeyDown = (event) => {
        if (event.key === ' ' || event.key === 'Enter') {
            event.preventDefault()
            onSelect()
        }
    }

    return (
        <Typography.Text>
            <span
                role="checkbox"
                aria-checked={selected}
                aria-label={title}
                tabIndex={0}
                onClick={onSelect}
                onKeyDown={onKeyDown}
                data-testid={`${idPrefix}-checkbox-${id}`}
            >
                {
                    selected ?
                        <FaCheckSquare
                            id={`${idPrefix}-${id}`}
                            className="ot-action"
                            title={title}
                            aria-hidden="true"
                        /> :
                        <FaSquare
                            id={`${idPrefix}-${id}`}
                            className="ot-hover-transparent-10 ot-action"
                            title={title}
                            aria-hidden="true"
                        />
                }
            </span>
        </Typography.Text>
    )
}
