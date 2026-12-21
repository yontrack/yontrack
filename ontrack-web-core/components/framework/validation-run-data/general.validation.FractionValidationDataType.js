import {Typography} from "antd";
import ThresholdValue from "@components/framework/validation-run-data/ThresholdValue";

/**
 * A fraction, its thresholds applying to its percentage (#2279), computed as the server does:
 * `numerator * 100 / denominator`, in whole numbers.
 *
 * @param size `inline` (default) or `card`
 * @param config Threshold config of the stamp, if any
 */
export default function FractionValidationDataType({numerator, denominator, size, config}) {
    const fraction = `${numerator} / ${denominator}`
    if (!denominator) {
        return <Typography.Text strong style={{fontVariantNumeric: 'tabular-nums'}}>{fraction}</Typography.Text>
    }
    const percentage = Math.trunc(numerator * 100 / denominator)
    return (
        <ThresholdValue
            title="Fraction"
            value={percentage}
            unit="%"
            scale={100}
            text={fraction}
            detail={`${percentage}%`}
            size={size}
            config={config}
        />
    )
}
