import {Space, Tag, Typography} from "antd";

/**
 * Schedule of the runs of a validation stamp (#2278): its cron, its time zone, and whether it runs on the
 * latest build of the branch (#2284).
 */
export default function Display({property}) {
    const cron = property.value?.cron
    const timeZone = property.value?.timeZone || 'UTC'
    const latestBuild = property.value?.runsOn === 'LATEST_BUILD'
    return (
        <Space size={4}>
            <Typography.Text>Scheduled</Typography.Text>
            <Tag><code>{cron}</code></Tag>
            <Typography.Text type="secondary">{timeZone}</Typography.Text>
            {latestBuild && <Typography.Text type="secondary">· on the latest build</Typography.Text>}
        </Space>
    )
}
