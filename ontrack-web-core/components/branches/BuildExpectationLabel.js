import {Popover, Space, Tag, Typography} from "antd";
import {FaHourglassHalf} from "react-icons/fa";
import {
    EXPECTATION_DISPLAY,
    expectationReasonText,
    rowExpectationSummary,
} from "@components/branches/validationExpectations";

/**
 * Label of a build's row in the branch builds view (#2283, #2291): "Running · 12 min", "Waiting · 3 min" or
 * "Stuck · 2 h 10 min", timed as the validations of its state are - from their start, or from the creation of
 * the build - and on hover the validations still pending and why each one is expected. Nothing when the build is not waiting for any validation.
 *
 * @param build Build, with its `validations` and `validationExpectations`
 */
export default function BuildExpectationLabel({build}) {
    const summary = rowExpectationSummary(build)
    if (!summary) return null
    const stampName = id =>
        build.validations?.find(v => String(v.validationStamp.id) === String(id))?.validationStamp?.name ?? `#${id}`
    const stuck = summary.state === 'STUCK'
    return (
        <Popover
            trigger={['hover', 'focus']}
            title="Pending validations"
            content={
                <Space orientation="vertical" size={4} data-testid={`build-expectation-list-${build.id}`}>
                    {
                        summary.expectations.map(expectation =>
                            <Space key={expectation.validationStampId} size={8}>
                                <Typography.Text strong>{stampName(expectation.validationStampId)}</Typography.Text>
                                <Tag color={EXPECTATION_DISPLAY[expectation.state].color}>
                                    {EXPECTATION_DISPLAY[expectation.state].label}
                                </Tag>
                                <Typography.Text type="secondary">{expectationReasonText(expectation)}</Typography.Text>
                            </Space>
                        )
                    }
                </Space>
            }
        >
            <Tag
                tabIndex={0}
                color={EXPECTATION_DISPLAY[summary.state].color}
                icon={stuck ? <FaHourglassHalf aria-hidden="true" focusable="false" style={{marginInlineEnd: 4}}/> : undefined}
                className="ot-build-expectation-label"
                data-testid={`build-expectation-label-${build.id}`}
            >
                {summary.label}
            </Tag>
        </Popover>
    )
}
