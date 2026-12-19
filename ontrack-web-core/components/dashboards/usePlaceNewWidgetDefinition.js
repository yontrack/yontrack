import {useContext, useEffect, useRef} from "react";
import {useRouter} from "next/router";
import {gql} from "graphql-request";
import {v4} from "uuid";
import {callGraphQL} from "@components/services/GraphQL";
import {DashboardContext} from "@components/dashboards/DashboardContextProvider";
import {placedDefinitionWidget} from "@components/dashboards/configurable/configurableWidget";

/**
 * Coming back from the widget designer, which was opened from "Add a widget" on a dashboard: the
 * address names the dashboard and the definition which was just published
 * (`dashboardWithNewWidgetDefinitionUri`). The dashboard goes into edition with the definition
 * placed on it, and it is up to the user to save it.
 *
 * The definition is taken off the address at once: reloading the page does not place it again.
 * Nothing is placed on a dashboard the user cannot edit, nor for a definition which is not a
 * published one the user sees.
 */
export default function usePlaceNewWidgetDefinition() {

    const router = useRouter()
    const {dashboard, startEditionWithWidget} = useContext(DashboardContext)

    const dashboardUuid = router.query.dashboard
    const definitionId = router.query.addWidgetDefinition
    const loaded = dashboard?.uuid
    const placed = useRef(null)

    useEffect(() => {
        if (!definitionId || !loaded || loaded !== dashboardUuid || placed.current === definitionId) return
        placed.current = definitionId
        callGraphQL({
            query: gql`
                query PlaceWidgetDefinition($id: String!) {
                    dashboardWidgets {
                        key
                        preferredHeight
                    }
                    widgetDefinition(id: $id) {
                        id
                        name
                        description
                        state
                        variables {
                            name
                            default
                        }
                    }
                }
            `,
            variables: {id: definitionId},
        }).then(data => {
            const widget = placedDefinitionWidget({
                definition: data?.widgetDefinition,
                dashboardWidgets: data?.dashboardWidgets,
                widgets: dashboard.widgets,
                uuid: `new-${v4()}`,
            })
            if (widget && dashboard.authorizations?.edit) {
                startEditionWithWidget(widget)
            }
        }).catch(() => {
            // Nothing is placed: the dashboard is displayed as it is
        }).finally(() => {
            router.replace({pathname: router.pathname, query: {dashboard: dashboardUuid}}, undefined, {shallow: true})
        })
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [definitionId, loaded, dashboardUuid])
}
