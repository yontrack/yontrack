import {createContext, useCallback, useContext, useEffect, useState} from "react";
import {gql} from "graphql-request";
import {
    deleteDashboardQuery,
    gqlDashboardFragment,
    saveDashboardQuery,
    selectDashboardQuery,
    shareDashboardQuery
} from "@components/dashboards/DashboardConstants";
import {Modal} from "antd";
import {GridTableContext} from "@components/grid/GridTableContext";
import {useRouter} from "next/router";
import {callGraphQL, useQuery} from "@components/services/GraphQL";
import ShareDashboardConfirmation, {
    privateWidgetDefinitions,
    shareDashboardOkText
} from "@components/dashboards/ShareDashboardConfirmation";

export const DashboardContext = createContext({
    /**
     * List of available dashboards
     */
    dashboards: [],
    /**
     * Selected dashboard
     */
    dashboard: {},
    /**
     * Records a nex layout for the widgets
     */
    recordLayout: (layout) => {
    },
    /**
     * Selecting a dashboard
     */
    selectDashboard: (value) => {
    },
    /**
     * Refreshing the dashboard
     */
    refresh: () => {
    },
    /**
     * Deletes the current dashboard
     */
    deleteDashboard: () => {
    },
    /**
     * Shares the current dashboard
     */
    shareDashboard: () => {
    },
    /**
     * Starts the edition of the current dashboard
     */
    startEdition: () => {
    },
    /**
     * Starts the edition of the current dashboard, with one more widget on it
     */
    startEditionWithWidget: (widget) => {
    },
    /**
     * Saving the edition
     */
    saveEdition: (layout) => {
    },
    /**
     * Cancelling the edition
     */
    cancelEdition: () => {
    },
    /**
     * Edition state
     */
    edition: false,
    /**
     * Edition being currently saved
     */
    saving: false,
    /**
     * Saves the configuration for a widget
     */
    saveWidget: (uuid, config) => {
    },
    /**
     * Adding a widget
     */
    addWidget: (widget) => {
    },
    /**
     * Deleting a widget
     */
    deleteWidget: (uuid) => {
    },
    /**
     * Registering a widget
     */
    registerWidget: (widget) => {
    },
    /**
     * Gets the human-readable name of a widget type from its key
     */
    widgetTypeName: (key) => undefined,
})

export default function DashboardContextProvider({children}) {

    const {clearExpandedId, setExpandable} = useContext(GridTableContext)

    // `Modal.useModal()` rather than the static `Modal.confirm`: the static one
    // renders into a detached root that never sees the ConfigProvider, so it
    // would stay light while the rest of the app is dark.
    const [modalApi, modalContextHolder] = Modal.useModal()

    const [dashboards, setDashboards] = useState([])
    const [dashboard, setDashboard] = useState()
    const [dashboardRefresh, setDashboardRefresh] = useState(0)

    const [edition, setEdition] = useState(false)
    const [saving, setSaving] = useState(false)
    const [copyDashboard, setCopyDashboard] = useState()

    const router = useRouter()

    const {data} = useQuery(
        gql`
            query UserDashboard {
                userDashboards {
                    ...DashboardData
                }
                userDashboard {
                    ...DashboardData
                }
                dashboardWidgets {
                    key
                    name
                }
            }

            ${gqlDashboardFragment}
        `,
        {
            deps: [dashboardRefresh, router.query.dashboard]
        }
    )

    useEffect(() => {
        if (data) {
            setDashboards(data.userDashboards)
            const dashboardId = router.query.dashboard
            const initialDashboard = data.userDashboards.find(it => it.uuid === dashboardId) ?? data.userDashboard
            setDashboard(initialDashboard)
        }
    }, [data, router.query.dashboard])

    const widgetLayout = (layout, uuid) => {
        const item = layout.find(it => it.i === uuid)
        if (item) {
            return {
                x: item.x,
                y: item.y,
                w: item.w,
                h: item.h,
            }
        } else {
            return null
        }
    }

    const recordLayout = (layout) => {
        setDashboard({
            ...dashboard,
            widgets: dashboard.widgets.map(widget => {
                return {
                    ...widget,
                    layout: widgetLayout(layout, widget.uuid) ?? widget.layout,
                }
            }),
        })
    }

    const selectDashboard = (value) => {
        if (dashboard?.uuid !== value.uuid) {
            clearExpandedId()
            setEdition(false)
            setDashboard(value)
            callGraphQL({
                query: selectDashboardQuery,
                variables: {uuid: value.uuid},
            })
        }
    }

    const refresh = () => {
        setDashboardRefresh(dashboardRefresh + 1)
    }

    /**
     * Sharing is confirmed first, since it cannot be undone. A shared dashboard uses only shared
     * widget definitions: the confirmation lists the private ones the dashboard uses, and
     * accepting it shares them with the dashboard, in one step.
     */
    const shareDashboard = () => {
        if (dashboard && dashboard.authorizations.share) {
            modalApi.confirm({
                title: "Sharing a dashboard",
                content: <ShareDashboardConfirmation dashboard={dashboard}/>,
                okText: shareDashboardOkText(dashboard),
                width: 520,
                onOk: () => callGraphQL({
                    query: shareDashboardQuery,
                    variables: {
                        uuid: dashboard.uuid,
                        shareWidgetDefinitions: privateWidgetDefinitions(dashboard).length > 0,
                    },
                }).then(data => {
                    const errors = data?.shareDashboard?.errors
                    if (errors?.length > 0) {
                        modalApi.error({
                            title: "The dashboard was not shared",
                            content: errors[0].message,
                        })
                    } else {
                        refresh()
                    }
                }),
            })
        }
    }

    const deleteDashboard = () => {
        if (dashboard && dashboard.authorizations.delete) {
            modalApi.confirm({
                title: "Deleting a dashboard",
                content: `Do you really want to delete the "${dashboard.name}" dashboard?`,
                okText: "Delete",
                okType: "danger",
                onOk: () => {
                    callGraphQL({
                        query: deleteDashboardQuery,
                        variables: {uuid: dashboard.uuid},
                    })
                    // Selects the default dashboard
                    refresh()
                }
            })
        }
    }

    const startEdition = () => {
        if (dashboard) {
            // Taking a backup of the current dashboard
            setCopyDashboard({
                ...dashboard,
                widgets: dashboard.widgets.map(widget => ({
                    ...widget,
                }))
            })
            // Stopping any expansion
            clearExpandedId()
            setExpandable(false)
            // Starting the edition
            setEdition(true)
        }
    }

    /**
     * Starts the edition of the current dashboard with one more widget on it: adding a widget
     * needs the edition, which is not started yet in the render which asks for both.
     */
    const startEditionWithWidget = (widget) => {
        if (dashboard) {
            startEdition()
            setDashboard(current => ({
                ...current,
                widgets: [...current.widgets, widget],
            }))
        }
    }

    const cancelEdition = () => {
        if (edition && copyDashboard) {
            setDashboard(copyDashboard)
            setCopyDashboard(null)
            setEdition(false)
            setExpandable(true)
        }
    }

    const saveEdition = async (layout) => {
        if (dashboard && edition) {
            setSaving(true)

            let current = dashboard

            for (let widget of widgets) {
                if (widget.widgetEdition()) {
                    const values = await widget.validate()
                    if (values) {
                        current = saveWidgetConfigInDashboard(current, widget.uuid, values)
                    } else {
                        // The form of this widget shows what is wrong: the dashboard stays in edition
                        setSaving(false)
                        return
                    }
                }
            }

            callGraphQL({
                query: saveDashboardQuery,
                variables: current,
            }).then(data => {
                // A refused dashboard is not saved: it stays in edition, with the reason
                const errors = data?.saveDashboard?.errors
                if (errors?.length > 0) {
                    modalApi.error({
                        title: "The dashboard was not saved",
                        content: errors[0].message,
                    })
                    return
                }
                setDashboard(current)
                setCopyDashboard(null)
                // OK
                setEdition(false)
                setExpandable(true)
                // Refresh the view
                refresh()
            }).finally(() => {
                setSaving(false)
            })
        }
    }

    const addWidget = (widget) => {
        if (dashboard && edition) {
            setDashboard({
                ...dashboard,
                widgets: [
                    ...dashboard.widgets,
                    widget,
                ]
            })
        }
    }

    const saveWidgetConfigInDashboard = (dashboard, uuid, config) => {
        return {
            ...dashboard,
            widgets: dashboard.widgets.map(widget => {
                if (uuid === widget.uuid) {
                    return {
                        ...widget,
                        config,
                    }
                } else {
                    return widget
                }
            })
        }
    }

    const saveWidget = (uuid, config) => {
        if (dashboard && edition) {
            setDashboard(prev => saveWidgetConfigInDashboard(prev, uuid, config))
        }
    }

    const deleteWidget = (uuid) => {
        if (dashboard && edition) {
            setDashboard({
                ...dashboard,
                widgets: dashboard.widgets.filter(it => it.uuid !== uuid)
            })
        }
    }

    const widgetTypeName = (key) => data?.dashboardWidgets?.find(it => it.key === key)?.name

    const [widgets, setWidgets] = useState([])

    const registerWidget = useCallback(({uuid, widgetEdition, validate}) => {
        const existing = widgets.find(it => it.uuid === uuid)
        if (existing) {
            setWidgets(prevWidgets => prevWidgets.map((c) => {
                if (c.uuid === uuid) {
                    return {uuid, widgetEdition, validate}
                } else {
                    return c
                }
            }))
        } else {
            setWidgets(prevWidgets => [...prevWidgets, {uuid, widgetEdition, validate}])
        }
        return () => {
            setWidgets(prev => prev.filter(c => c.uuid !== uuid))
        }
    }, [])

    const context = {
        dashboards,
        dashboard,
        recordLayout,
        selectDashboard,
        refresh,
        shareDashboard,
        deleteDashboard,
        startEdition,
        startEditionWithWidget,
        saveEdition,
        cancelEdition,
        edition,
        saving,
        addWidget,
        saveWidget,
        deleteWidget,
        registerWidget,
        widgetTypeName,
    }

    return (
        <>
            {modalContextHolder}
            <DashboardContext.Provider value={context}>
                {children}
            </DashboardContext.Provider>
        </>
    )
}
