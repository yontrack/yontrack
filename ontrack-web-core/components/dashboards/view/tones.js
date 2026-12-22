import {theme} from "antd";
import {FaCheckCircle, FaExclamationTriangle, FaInfoCircle, FaTimesCircle} from "react-icons/fa";
import {isBinding, resolveBinding} from "@components/dashboards/view/bindings";

/**
 * The tones a block shows a value in - `ViewSchema.TONES` on the backend. Never a free colour:
 * each tone is a token of the theme, so that it follows the dark theme, and every tone but
 * `neutral` has its icon, so that the colour is never the only signal (WCAG 1.4.1).
 *
 * The `*Text` tokens of antd are the ones meant for text on the background of the page.
 */
const TONES = {
    success: {token: 'colorSuccessText', icon: FaCheckCircle, label: "Success"},
    warning: {token: 'colorWarningText', icon: FaExclamationTriangle, label: "Warning"},
    error: {token: 'colorErrorText', icon: FaTimesCircle, label: "Error"},
    info: {token: 'colorInfoText', icon: FaInfoCircle, label: "Info"},
    neutral: {token: undefined, icon: undefined, label: "Neutral"},
}

/**
 * Is it one of the tones?
 */
export const isTone = (value) => typeof value === 'string' && Object.prototype.hasOwnProperty.call(TONES, value)

/**
 * Value of a tone option written in a view, in a given scope: a literal tone, or a binding.
 * Anything else is no tone.
 *
 * A block reading a tone item by item - the cells of a column - resolves it with the scope of each
 * item.
 */
export function resolveTone(option, scope) {
    const value = isBinding(option) ? resolveBinding(option, scope) : option
    return isTone(value) ? value : undefined
}

/**
 * Shows what it holds in a tone: its colour and, before it, its icon. Without a known tone, it
 * shows what it holds as it is.
 *
 * @param tone One of the tones, or anything else for no tone
 * @param block Is this a block-level element (a line of a list) rather than an inline one?
 */
export default function Toned({tone, block = false, children}) {
    const {token} = theme.useToken()
    if (!isTone(tone)) return children
    const {token: colour, icon: Icon, label} = TONES[tone]
    const Element = block ? 'div' : 'span'
    return (
        <Element
            data-tone={tone}
            style={{
                color: colour ? token[colour] : undefined,
                display: block ? 'flex' : 'inline-flex',
                alignItems: 'baseline',
                gap: '0.35em',
            }}
        >
            {Icon && <Icon role="img" aria-label={label} style={{flex: 'none', alignSelf: 'center'}}/>}
            {block ? <div style={{flex: 1, minWidth: 0}}>{children}</div> : <span>{children}</span>}
        </Element>
    )
}
