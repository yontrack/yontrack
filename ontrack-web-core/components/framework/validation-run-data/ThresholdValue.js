import {Space, Typography} from "antd";
import {
    BigFigure,
    ProportionBar,
    RunDataTitle,
    STATUS_COLORS,
    ThresholdGauge,
    ThresholdLine,
    thresholdsTooltip,
    WithTooltip,
} from "@components/framework/validation-run-data/RunDataParts";
import {RUN_DATA_CARD, thresholdStatus, thresholdTexts} from "@components/framework/validation-run-data/runDataModel";

/**
 * A value measured against a threshold config (#2279), shared by the number, percentage and
 * fraction run data.
 *
 * @param title Title of the card
 * @param value Value the thresholds apply to
 * @param unit Unit of the value, `%` for a percentage
 * @param scale Upper end of the scale, 100 for a percentage; a percentage is drawn as a bar inline
 * @param text What is shown of the value, the value and its unit by default
 * @param detail Smaller text next to the value
 * @param size `inline` (default) or `card`
 * @param config Threshold config of the stamp, if any
 */
export default function ThresholdValue({title, value, unit = '', scale, text, detail, size, config}) {
    const texts = thresholdTexts(config, unit)
    const status = thresholdStatus(config, value)
    const shown = text ?? `${value}${unit}`
    const direction = config && (texts.warning || texts.failure) ?
        (config.okIfGreater === false ? 'lower is better' : 'higher is better') : null

    if (size !== RUN_DATA_CARD) {
        return (
            <WithTooltip title={thresholdsTooltip(texts)}>
                <Space size={8}>
                    {
                        scale &&
                        <ProportionBar
                            label={`${value}${unit}`}
                            width={90}
                            height={6}
                            segments={[{value: Math.min(value, scale), color: STATUS_COLORS[status] ?? STATUS_COLORS.PASSED}, {value: Math.max(0, scale - value), color: 'transparent'}]}
                        />
                    }
                    <Typography.Text strong style={{fontVariantNumeric: 'tabular-nums'}}>{shown}</Typography.Text>
                    {detail && <Typography.Text type="secondary" style={{fontSize: 12}}>{detail}</Typography.Text>}
                </Space>
            </WithTooltip>
        )
    }

    return (
        <Space orientation="vertical" size={4} style={{width: '100%'}}>
            <RunDataTitle>{title}</RunDataTitle>
            <BigFigure value={shown} suffix={[detail, direction].filter(Boolean).join(' · ') || null}/>
            <ThresholdGauge config={config} value={value} scale={scale} unit={unit}/>
            <ThresholdLine warning={texts.warning} failure={texts.failure}/>
        </Space>
    )
}
