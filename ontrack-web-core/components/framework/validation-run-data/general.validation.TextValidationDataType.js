import {Space, theme, Tooltip, Typography} from "antd";
import {RunDataTitle} from "@components/framework/validation-run-data/RunDataParts";
import {RUN_DATA_CARD} from "@components/framework/validation-run-data/runDataModel";

/**
 * A free text (#2279): one line inline, the full text in a tooltip; a quote of at most four lines
 * on the card, keeping its line breaks.
 *
 * @param size `inline` (default) or `card`
 */
export default function TextValidationDataType({value, size}) {
    const {token} = theme.useToken()

    if (size !== RUN_DATA_CARD) {
        return (
            <Tooltip title={<span style={{whiteSpace: 'pre-wrap'}}>{value}</span>}>
                <span
                    data-testid="run-data-text"
                    style={{
                        display: 'inline-block',
                        maxWidth: 360,
                        whiteSpace: 'nowrap',
                        overflow: 'hidden',
                        textOverflow: 'ellipsis',
                        verticalAlign: 'bottom',
                    }}
                >
                    {value}
                </span>
            </Tooltip>
        )
    }

    return (
        <Space orientation="vertical" size={4} style={{width: '100%'}}>
            <RunDataTitle>Text</RunDataTitle>
            <div
                data-testid="run-data-text"
                style={{
                    whiteSpace: 'pre-wrap',
                    fontSize: 12.5,
                    borderLeft: `3px solid ${token.colorBorder}`,
                    backgroundColor: token.colorFillQuaternary,
                    borderRadius: '0 6px 6px 0',
                    padding: '4px 10px',
                    display: '-webkit-box',
                    WebkitLineClamp: 4,
                    WebkitBoxOrient: 'vertical',
                    overflow: 'hidden',
                }}
            >
                {value}
            </div>
        </Space>
    )
}
