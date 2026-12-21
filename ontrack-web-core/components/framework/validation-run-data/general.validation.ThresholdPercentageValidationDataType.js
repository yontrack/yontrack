import ThresholdValue from "@components/framework/validation-run-data/ThresholdValue";

/**
 * A percentage measured against thresholds (#2279).
 *
 * @param size `inline` (default) or `card`
 * @param config Threshold config of the stamp, if any
 */
export default function ThresholdPercentageValidationDataType({value, size, config}) {
    return <ThresholdValue title="Percentage" value={value} unit="%" scale={100} size={size} config={config}/>
}
