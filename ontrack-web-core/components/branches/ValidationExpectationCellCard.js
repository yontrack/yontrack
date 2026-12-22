import {useCallback, useState} from "react";
import {useEscapeToClose} from "@components/common/useEscapeToClose";
import {Popover, Space, Typography} from "antd";
import ValidationStampImage from "@components/validationStamps/ValidationStampImage";
import {buildKnownName} from "@components/common/Titles";
import {StateSection} from "@components/branches/ValidationRunCellState";

/**
 * Hover card of a validation cell without any run, which the build is expected to get (#2283, #2284): the stamp,
 * the build and the State section. The card of a cell with a run (`ValidationRunCellCard`) has the same
 * State section, among its others.
 *
 * It opens on the hover and on the focus of `children`, and Escape dismisses it (WCAG 1.4.13).
 *
 * @param build Build of the cell
 * @param validationStamp Validation stamp of the cell
 * @param expectation Expectation of the validation for the build
 * @param children Trigger of the card
 */
export default function ValidationExpectationCellCard({build, validationStamp, expectation, children}) {
    const [open, setOpen] = useState(false)
    const close = useCallback(() => setOpen(false), [])
    useEscapeToClose(open, close)
    return (
        <Popover
            trigger={['hover', 'focus']}
            placement="bottom"
            open={open}
            onOpenChange={setOpen}
            content={
                <div
                    data-testid={`validation-expectation-card-${build.id}-${validationStamp.id}`}
                    style={{width: 360}}
                >
                    <Space orientation="vertical" size={12} style={{width: '100%'}}>
                        <Space size={8}>
                            <ValidationStampImage validationStamp={validationStamp} size={24}/>
                            <Typography.Text strong>{validationStamp.name}</Typography.Text>
                            <Typography.Text type="secondary">{buildKnownName(build)}</Typography.Text>
                        </Space>
                        <StateSection expectation={expectation} validationStamp={validationStamp}/>
                    </Space>
                </div>
            }
        >
            <span style={{display: 'inline-flex', verticalAlign: 'middle'}}>
                {children}
            </span>
        </Popover>
    )
}
