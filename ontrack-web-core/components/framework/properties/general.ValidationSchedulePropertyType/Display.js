import {Space, Tag, Typography} from "antd";

/**
 * Schedule of the runs of a validation stamp (#2278): its cron and its time zone.
 */
export default function Display({property}) {
    const cron = property.value?.cron
    const timeZone = property.value?.timeZone || 'UTC'
    return (
        <Space size={4}>
            <Typography.Text>Scheduled</Typography.Text>
            <Tag><code>{cron}</code></Tag>
            <Typography.Text type="secondary">{timeZone}</Typography.Text>
        </Space>
    )
}
