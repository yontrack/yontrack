import {Space, Typography} from "antd";
import {FaRegClock} from "react-icons/fa";
import ValidationStamp from "@components/validationStamps/ValidationStamp";
import AnnotatedDescription from "@components/common/AnnotatedDescription";
import {isScheduledOnLatestBuild} from "@components/branches/validationExpectations";

/**
 * Validation stamp header for the validation stamp columns in a list of builds.
 *
 * A validation stamp which only runs on a schedule, on the latest build of the branch (#2284), gets a
 * clock badge, and its tooltip says so.
 *
 * @param validationStamp Validation stamp to display, with its `validationSchedule` when loaded
 * @param selectable If the validation stamp can be selected instead of linking to the validation stamp page
 * @param tooltip Alternative tooltip
 * @param selected Current selection for this header (used only if `selectable` is `true`)
 * @param onSelect Callback on selection (used only if `selectable` is `true`)
 */
export default function ValidationStampHeader({
                                                  validationStamp,
                                                  selectable,
                                                  tooltip,
                                                  selected, onSelect,
                                              }) {
    const scheduled = isScheduledOnLatestBuild(validationStamp)
    const schedule = validationStamp.validationSchedule
    const scheduleText = scheduled ?
        `Runs on a schedule on the latest build: ${schedule.description}${schedule.description?.includes(schedule.timeZone) ? '' : ` (${schedule.timeZone})`}` :
        null
    const stamp = <ValidationStamp
        validationStamp={validationStamp}
        displayImage={true}
        displayText={false}
        tooltip={
            tooltip ?? (scheduled ?
                <Space orientation="vertical">
                    <Typography.Text>{validationStamp.name}</Typography.Text>
                    <AnnotatedDescription entity={validationStamp}/>
                    <Typography.Text type="secondary" data-testid={`validation-stamp-scheduled-tooltip-${validationStamp.id}`}>
                        {scheduleText}
                    </Typography.Text>
                </Space> :
                undefined)
        }
        displayTooltip={true}
        displayLink={!selectable}
        onClick={selectable && onSelect ? onSelect : undefined}
        selectable={selectable}
        selected={selected}
        imageSize={26}
    />
    if (!scheduled) return stamp
    return (
        <span className="ot-validation-stamp-scheduled-header">
            {stamp}
            <span
                className="ot-validation-stamp-scheduled-badge"
                role="img"
                aria-label={`${validationStamp.name}: ${scheduleText}`}
                data-testid={`validation-stamp-scheduled-badge-${validationStamp.id}`}
            >
                <FaRegClock aria-hidden="true" focusable="false"/>
            </span>
        </span>
    )
}
