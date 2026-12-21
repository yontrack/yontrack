import {Space, theme, Typography} from "antd";
import Link from "next/link";
import {FaMedal} from "react-icons/fa";
import {buildUri, promotionRunUri} from "@components/common/Links";
import {RunDataTitle} from "@components/framework/validation-run-data/RunDataParts";
import {RUN_DATA_CARD} from "@components/framework/validation-run-data/runDataModel";

/**
 * The promotion of a linked build which validated this one (#2279).
 *
 * @param size `inline` (default) or `card`
 */
export default function OnPromotionValidationDataType({buildId, project, branch, build, promotion, promotionRunId, size}) {
    const {token} = theme.useToken()
    const promotionLink =
        <Link href={promotionRunUri({id: promotionRunId})} title="Promotion of the linked build">
            <FaMedal aria-hidden="true" style={{marginRight: 4, verticalAlign: -2}}/>
            <b>{promotion}</b>
        </Link>

    if (size !== RUN_DATA_CARD) {
        return (
            <Space data-testid="on-promotion-run-data" size={6}>
                <Link href={buildUri({id: buildId})} title="Linked build">
                    <Typography.Text type="secondary">{project}</Typography.Text> <b>{build}</b>
                </Link>
                <Typography.Text type="secondary" aria-hidden="true">·</Typography.Text>
                {promotionLink}
            </Space>
        )
    }

    return (
        <Space orientation="vertical" size={6} style={{width: '100%'}} data-testid="on-promotion-run-data">
            <RunDataTitle>Promoted dependency</RunDataTitle>
            <div
                style={{
                    border: `1px solid ${token.colorBorderSecondary}`,
                    borderRadius: 6,
                    padding: '6px 10px',
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'end',
                    gap: 8,
                }}
            >
                <Link href={buildUri({id: buildId})} title="Linked build" style={{color: 'inherit'}}>
                    <div style={{fontSize: 11, color: token.colorTextSecondary}}>{[project, branch].filter(Boolean).join(' · ')}</div>
                    <div style={{fontWeight: 600}}>{build}</div>
                </Link>
                {promotionLink}
            </div>
            <Typography.Text type="secondary" style={{fontSize: 12}}>
                Validated when {build} was promoted to {promotion}
            </Typography.Text>
        </Space>
    )
}
