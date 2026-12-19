import FormDialog, {useFormDialog} from "@components/form/FormDialog";
import {useQuery} from "@components/services/GraphQL";
import {gql} from "graphql-request";
import {useState} from "react";
import {Button, Col, Input, Popconfirm, Row, Space, Typography} from "antd";
import Router from "next/router";
import SelectableWidget from "@components/dashboards/SelectableWidget";
import {FaPlus, FaSearch} from "react-icons/fa";
import {widgetDesignerUri} from "@components/common/Links";
import {CONFIGURABLE_WIDGET_KEY, definitionAsWidget} from "@components/dashboards/configurable/configurableWidget";

const noWidgets = []

/**
 * What can be added to a dashboard: the built-in widgets, and each published widget definition the
 * user can see - their own, and the shared ones - as the configurable widget displaying it. The
 * configurable widget itself is not offered: it is nothing without a definition.
 *
 * @param data Result of the query of the dialog
 * @return Widgets `{key, name, description, defaultConfig, preferredHeight}`, sorted by name; the
 * ones of a definition also have its `definitionId`
 */
export const selectableWidgets = (data) => {
    const widgets = data?.dashboardWidgets ?? noWidgets
    const configurableWidget = widgets.find(it => it.key === CONFIGURABLE_WIDGET_KEY)
    return [
        ...widgets.filter(it => it.key !== CONFIGURABLE_WIDGET_KEY),
        ...(data?.widgetDefinitions ?? noWidgets).map(it => definitionAsWidget(it, configurableWidget)),
    ].sort((a, b) => a.name.localeCompare(b.name))
}

export const useWidgetSelectionDialog = ({onAddWidget}) => {
    return useFormDialog({
        onAddWidget,
    })
}

/**
 * The widgets which can be added to a dashboard in edition. "Create a new widget..." opens the
 * widget designer on a new definition, which comes back to this dashboard once published: the
 * definition is then placed on it (`usePlaceNewWidgetDefinition`).
 *
 * @param widgetSelectionDialog The dialog, from `useWidgetSelectionDialog`
 * @param dashboard The dashboard in edition
 */
export default function WidgetSelectionDialog({widgetSelectionDialog, dashboard}) {

    const {data} = useQuery(
        gql`
            query DashboardWidgets {
                dashboardWidgets {
                    key
                    name
                    description
                    defaultConfig
                    preferredHeight
                }
                widgetDefinitions(state: PUBLISHED) {
                    id
                    name
                    description
                    variables {
                        name
                        default
                    }
                }
            }
        `,
        {
            // The definitions are loaded again each time the dialog opens: one may just have been published
            deps: [widgetSelectionDialog.open],
        }
    )
    const availableWidgets = selectableWidgets(data)

    const [token, setToken] = useState('')

    const onSearch = (e) => {
        setToken(e.target.value.toLowerCase())
    }

    const onAddWidget = (widgetDef) => {
        // Selecting the widget
        widgetSelectionDialog.onAddWidget(widgetDef)
        // Closing the dialog
        widgetSelectionDialog.setOpen(false)
    }

    return (
        <>
            <FormDialog
                dialog={widgetSelectionDialog}
                hasOk={false}
                width={800}
                height={600}
                header={
                    <Row>
                        <Col span={8}>
                            <Typography.Title level={4}>Select widget</Typography.Title>
                        </Col>
                        <Col span={16} style={{width: '100%', textAlign: 'right'}}>
                            <Space>
                                {
                                    dashboard?.uuid &&
                                    <Popconfirm
                                        title="Creating a widget definition"
                                        description={
                                            <div style={{maxWidth: 320}}>
                                                The widget designer opens in place of this dashboard, and the
                                                new widget is added to it once its definition is published.
                                                The changes to this dashboard which are not saved yet are lost.
                                            </div>
                                        }
                                        okText="Open the designer"
                                        onConfirm={() => Router.push(widgetDesignerUri({dashboard: dashboard.uuid}))}
                                    >
                                        <Button
                                            icon={<FaPlus aria-hidden={true}/>}
                                            data-testid="widget-selection-create-definition"
                                        >
                                            Create a new widget...
                                        </Button>
                                    </Popconfirm>
                                }
                                <Input
                                    prefix={<FaSearch/>}
                                    placeholder="Search for widgets"
                                    allowClear={true}
                                    onChange={onSearch}
                                    style={{
                                        width: 200,
                                    }}
                                />
                            </Space>
                        </Col>
                    </Row>
                }
            >
                <Row wrap gutter={[8, 8]}>
                    {
                        availableWidgets
                            .filter(availableWidget => {
                                return !token || availableWidget.name.toLowerCase().indexOf(token) >= 0
                            })
                            .map(availableWidget =>
                            <Col span={12} key={availableWidget.definitionId ?? availableWidget.key}>
                                <SelectableWidget
                                    widgetDef={availableWidget}
                                    addWidget={onAddWidget}
                                />
                            </Col>
                        )
                    }
                </Row>
            </FormDialog>
        </>
    )
}