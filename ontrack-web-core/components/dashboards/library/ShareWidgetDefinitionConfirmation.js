import {Space, Typography} from "antd";

/**
 * What sharing a widget definition does, before it is done: every user sees it, and it cannot be
 * made private again.
 */
export default function ShareWidgetDefinitionConfirmation({definition}) {
    return (
        <Space orientation="vertical" data-testid="share-widget-definition-confirmation">
            <Typography.Text>
                The &quot;{definition.name}&quot; widget definition will be visible to all users, who
                can place it on their dashboards.
            </Typography.Text>
            <Typography.Text type="secondary">
                Sharing cannot be undone: a shared widget definition cannot be made private again.
            </Typography.Text>
        </Space>
    )
}
