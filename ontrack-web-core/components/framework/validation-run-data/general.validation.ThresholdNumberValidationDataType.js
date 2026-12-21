import ThresholdValue from "@components/framework/validation-run-data/ThresholdValue";

/**
 * A number measured against thresholds (#2279).
 *
 * @param size `inline` (default) or `card`
 * @param config Threshold config of the stamp, if any
 */
export default function ThresholdNumberValidationDataType({value, size, config}) {
    return <ThresholdValue title="Value" value={value} size={size} config={config}/>
}
