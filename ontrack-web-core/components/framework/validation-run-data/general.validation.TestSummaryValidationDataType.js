import {Space, Tag, Typography} from "antd";
import {
    BigFigure,
    ProportionBar,
    RunDataTitle,
    STATUS_COLORS,
    Swatch,
    ThresholdLine,
    thresholdsTooltip,
    WithTooltip,
} from "@components/framework/validation-run-data/RunDataParts";
import {formatCount, RUN_DATA_CARD, testSummaryRate} from "@components/framework/validation-run-data/runDataModel";

/** The rules of the config, in words. */
const configTexts = (config) => config ? {
    warning: config.warningIfSkipped ? 'Warns on skipped tests' : null,
    failure: ['Fails on any failure', config.failWhenNoResults ? 'fails without results' : null].filter(Boolean).join(', '),
} : {warning: null, failure: null}

/**
 * The summary of a test run (#2279): passed, skipped and failed tests.
 *
 * @param size `inline` (default) or `card`
 * @param config Config of the stamp, if any: `{warningIfSkipped, failWhenNoResults}`
 */
export default function TestSummaryValidationDataType({passed = 0, skipped = 0, failed = 0, total, size, config}) {
    const count = total ?? (passed + skipped + failed)
    const texts = configTexts(config)
    const bar = (props) =>
        <ProportionBar
            label={`${passed} passed, ${skipped} skipped, ${failed} failed`}
            segments={[
                {value: passed, color: STATUS_COLORS.PASSED},
                {value: skipped, color: STATUS_COLORS.WARNING},
                {value: failed, color: STATUS_COLORS.FAILED},
            ]}
            {...props}
        />

    if (count === 0) {
        return (
            <WithTooltip title={thresholdsTooltip(texts)}>
                <Tag>No tests ran</Tag>
            </WithTooltip>
        )
    }

    if (size !== RUN_DATA_CARD) {
        const text = failed === 0 && skipped === 0 ?
            `All ${formatCount(passed)} passed` :
            [
                failed > 0 ? `${formatCount(failed)} failed` : null,
                skipped > 0 ? `${formatCount(skipped)} skipped` : null,
                `${formatCount(count)} tests`,
            ].filter(Boolean).join(' · ')
        return (
            <WithTooltip title={thresholdsTooltip(texts)}>
                <Space size={8}>
                    {bar({width: 90, height: 6})}
                    <Typography.Text style={{fontSize: 12, fontVariantNumeric: 'tabular-nums'}}>{text}</Typography.Text>
                </Space>
            </WithTooltip>
        )
    }

    const legend = (n, label, color, strong) =>
        <Typography.Text strong={strong} style={{fontSize: 12, fontVariantNumeric: 'tabular-nums'}}>
            <Swatch color={color}/>
            {formatCount(n)} {label}
        </Typography.Text>

    return (
        <Space orientation="vertical" size={8} style={{width: '100%'}}>
            <RunDataTitle>Tests · {formatCount(count)}</RunDataTitle>
            <BigFigure value={`${testSummaryRate({passed, skipped, failed})}%`} suffix="passed"/>
            {bar()}
            <Space size={[14, 0]} wrap>
                {legend(passed, 'passed', STATUS_COLORS.PASSED)}
                {legend(skipped, 'skipped', STATUS_COLORS.WARNING)}
                {legend(failed, 'failed', STATUS_COLORS.FAILED, failed > 0)}
            </Space>
            <ThresholdLine warning={texts.warning} failure={texts.failure}/>
        </Space>
    )
}
