import {Space, Typography} from "antd";

/**
 * The private widget definitions a dashboard uses: a shared dashboard uses only shared
 * definitions, so they are shared together with it.
 */
export const privateWidgetDefinitions = (dashboard) => dashboard?.privateWidgetDefinitions ?? []

/**
 * Text of the button which confirms the sharing of a dashboard: it says what is shared.
 */
export const shareDashboardOkText = (dashboard) => {
    const count = privateWidgetDefinitions(dashboard).length
    if (count === 0) {
        return "Share the dashboard"
    } else if (count === 1) {
        return "Share the dashboard and its widget definition"
    } else {
        return `Share the dashboard and its ${count} widget definitions`
    }
}

/**
 * What sharing a dashboard does, before it is done: the dashboard becomes visible to all users,
 * together with the private widget definitions it uses, and neither can be made private again.
 */
export default function ShareDashboardConfirmation({dashboard}) {
    const definitions = privateWidgetDefinitions(dashboard)
    return (
        <Space orientation="vertical" data-testid="share-dashboard-confirmation">
            <Typography.Text>
                The &quot;{dashboard.name}&quot; dashboard will be visible to all users.
            </Typography.Text>
            {
                definitions.length > 0 &&
                <div data-testid="share-dashboard-definitions">
                    <Typography.Text>
                        {
                            definitions.length === 1
                                ? "It uses a widget definition which is private. A shared dashboard uses only shared definitions: it will be shared too."
                                : "It uses widget definitions which are private. A shared dashboard uses only shared definitions: they will be shared too."
                        }
                    </Typography.Text>
                    <ul>
                        {
                            definitions.map(definition => (
                                <li key={definition.id}
                                    data-testid={`share-dashboard-definition-${definition.id}`}>
                                    {definition.name}
                                </li>
                            ))
                        }
                    </ul>
                </div>
            }
            <Typography.Text type="secondary">
                {
                    definitions.length > 0
                        ? "Sharing cannot be undone: a shared dashboard or a shared widget definition cannot be made private again."
                        : "Sharing cannot be undone: a shared dashboard cannot be made private again."
                }
            </Typography.Text>
        </Space>
    )
}
