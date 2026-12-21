import {SeverityCounts} from "@components/framework/validation-run-data/RunDataParts";
import {formatCount, severityTotal} from "@components/framework/validation-run-data/runDataModel";

/**
 * Counts of critical, high, medium and low issues (#2279).
 *
 * {"levels":{"CRITICAL":0,"HIGH":3,"MEDIUM":11,"LOW":4}}
 *
 * @param size `inline` (default) or `card`
 * @param config CHML config of the stamp, if any
 */
export default function CHMLValidationDataType({levels, size, config}) {
    const total = severityTotal(levels)
    return (
        <SeverityCounts
            levels={levels}
            size={size}
            config={config}
            title={`Issues by severity · ${formatCount(total)}`}
        />
    )
}
