import {Button, Card, Space, Tag, Tooltip, Typography} from "antd";
import {FaPlus} from "react-icons/fa";

export default function SelectableWidget({widgetDef, addWidget}) {
    return (
        <>
            <Card
                data-testid={widgetDef.definitionId ? `widget-definition-${widgetDef.definitionId}` : undefined}
                title={widgetDef.name}
                extra={
                    <Space>
                        {
                            widgetDef.definitionId &&
                            <Tag>Widget definition</Tag>
                        }
                        <Tooltip key="add" title={`Add the "${widgetDef.name}" widget to the dashboard`}>
                            <Button type="primary" onClick={() => addWidget(widgetDef)} icon={<FaPlus/>}/>
                        </Tooltip>
                    </Space>
                }
                style={{height: '100%'}}
            >
                <p>
                    <Typography.Text type="secondary">{widgetDef.description}</Typography.Text>
                </p>
            </Card>
        </>
    )
}