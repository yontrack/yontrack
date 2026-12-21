import {Space, theme, Tooltip, Typography} from "antd";
import {RunDataTitle} from "@components/framework/validation-run-data/RunDataParts";
import {formatCount, metricsEntries, RUN_DATA_CARD} from "@components/framework/validation-run-data/runDataModel";

/** Number of metrics shown inline, and in the table of the card */
const INLINE_CAP = 3
const CARD_CAP = 8

/**
 * Named metrics (#2279), sorted by name.
 *
 * {"metrics":{"p50":112.4,"p95":381.9}}
 *
 * @param size `inline` (default) or `card`
 */
export default function MetricsValidationDataType({metrics, size}) {
    const {token} = theme.useToken()
    const total = Object.keys(metrics ?? {}).length

    if (size !== RUN_DATA_CARD) {
        const {shown, more} = metricsEntries(metrics, INLINE_CAP)
        const all = metricsEntries(metrics, total).shown
        return (
            <Space size={6} data-testid="run-data-metrics">
                <Typography.Text style={{fontSize: 12, fontVariantNumeric: 'tabular-nums'}}>
                    {shown.map(([name, value], index) =>
                        <span key={name}>
                            {index > 0 && ' · '}
                            <Typography.Text type="secondary" style={{fontSize: 12}}>{name}</Typography.Text>
                            {' '}<b>{formatCount(value)}</b>
                        </span>
                    )}
                </Typography.Text>
                {
                    more > 0 &&
                    <Tooltip title={all.map(([name, value]) => `${name}: ${formatCount(value)}`).join(', ')}>
                        <Typography.Text type="secondary" style={{fontSize: 12}}>+{more} more</Typography.Text>
                    </Tooltip>
                }
            </Space>
        )
    }

    const {shown, more} = metricsEntries(metrics, CARD_CAP)
    const cell = {padding: '3px 0', borderBottom: `1px solid ${token.colorBorderSecondary}`}
    return (
        <Space orientation="vertical" size={4} style={{width: '100%'}}>
            <RunDataTitle>Metrics · {total}</RunDataTitle>
            <table style={{width: '100%', borderCollapse: 'collapse', fontSize: 12.5}}>
                <tbody>
                {shown.map(([name, value]) =>
                    <tr key={name}>
                        <td style={cell}>{name}</td>
                        <td style={{...cell, textAlign: 'right', fontWeight: 600, fontVariantNumeric: 'tabular-nums'}}>{formatCount(value)}</td>
                    </tr>
                )}
                </tbody>
            </table>
            {more > 0 && <Typography.Text type="secondary" style={{fontSize: 12}}>+{more} more</Typography.Text>}
        </Space>
    )
}
