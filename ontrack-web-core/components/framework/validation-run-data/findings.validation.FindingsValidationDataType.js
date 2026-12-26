import {Tag} from "antd";
import {FaCheck} from "react-icons/fa";
import {SeverityCounts, WithTooltip, thresholdsTooltip} from "@components/framework/validation-run-data/RunDataParts";
import {
    RUN_DATA_CARD,
    chmlThresholdTexts,
    findingsTotal,
} from "@components/framework/validation-run-data/runDataModel";
import {findingsCountText, kindName} from "@components/extension/findings/findingsModel";

/**
 * The report of a security scan (#2279).
 *
 * {"levels":{"CRITICAL":1,"HIGH":0,"MEDIUM":2,"LOW":0},"unknown":1,"accepted":3,"kind":"IMAGE","component":"frontend"}
 *
 * `kind` and `component` are absent from older runs, and `component` from untagged scans: the
 * title of the card says them only when present — "Image scan · frontend · 3 findings".
 *
 * @param size `inline` (default) or `card`
 * @param config CHML config of the stamp, if any
 */
export default function FindingsValidationDataType({levels, unknown = 0, accepted = 0, kind, component, size, config}) {
    const total = findingsTotal({levels, unknown, accepted})

    if (size !== RUN_DATA_CARD && total === 0) {
        return (
            <WithTooltip title={thresholdsTooltip(chmlThresholdTexts(config))}>
                <Tag color="success" icon={<FaCheck aria-hidden="true" style={{marginRight: 4}}/>}>No findings</Tag>
            </WithTooltip>
        )
    }

    const scan = kind ? `${kindName(kind)} scan` : 'Security scan'
    return (
        <SeverityCounts
            levels={levels}
            unknown={unknown}
            accepted={accepted}
            size={size}
            config={config}
            title={[scan, component, findingsCountText(total)].filter(Boolean).join(' · ')}
        />
    )
}
