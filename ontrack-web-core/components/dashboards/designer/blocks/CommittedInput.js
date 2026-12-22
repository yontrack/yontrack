import {useState} from "react";
import {Input} from "antd";

/**
 * A text committed when the field is left, or on Enter: a name, which must not change at each
 * keystroke.
 *
 * @param value The committed text
 * @param onCommit Called with a new text. Returning `false` refuses it: the field shows `value`
 * again. Anything else leaves the field as it is - the caller saying why, if it refused it.
 * @param onUnchanged Called when the text committed is `value` again
 */
export default function CommittedInput({id, value, onCommit, onUnchanged, ...props}) {
    const [text, setText] = useState(value)
    const [last, setLast] = useState(value)
    if (value !== last) {
        setLast(value)
        setText(value)
    }
    const commit = () => {
        if (text === value) {
            onUnchanged?.()
        } else if (onCommit(text) === false) {
            setText(value)
        }
    }
    return (
        <Input
            {...props}
            id={id}
            data-testid={id}
            value={text}
            onChange={e => setText(e.target.value)}
            onBlur={commit}
            onPressEnter={commit}
        />
    )
}
