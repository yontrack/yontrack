import {useContext, useEffect} from "react";
import {DashboardWidgetCellContext} from "@components/dashboards/DashboardWidgetCellContextProvider";
import {useQuery} from "@components/services/GraphQL";
import LoadingContainer from "@components/common/LoadingContainer";
import PaddedContent from "@components/common/PaddedContent";
import ViewRenderer from "@components/dashboards/view/ViewRenderer";
import useWidgetDefinition from "@components/dashboards/configurable/useWidgetDefinition";
import {checkQueryDocument} from "@components/dashboards/configurable/queryDocument";
import {checkVariableValues, graphQLVariables} from "@components/dashboards/configurable/configurableWidget";
import ConfigurableWidgetNotice, {
    WidgetDefinitionError,
    WidgetDefinitionUnavailable,
} from "@components/dashboards/configurable/ConfigurableWidgetNotice";

const DEFAULT_TITLE = "Configurable widget"

/**
 * The configurable widget: displays a published widget definition, by running its query with the
 * values of this cell and giving the result to its view.
 *
 * The query runs in the browser, as whoever looks at the dashboard: a shared widget shows each
 * viewer only what they may see.
 *
 * @param definition ID of the widget definition
 * @param variables Values of the variables of the definition, by name
 */
export default function ConfigurableWidget({definition, variables}) {

    const {definition: loadedDefinition, loading, error} = useWidgetDefinition(definition)

    const {setTitle} = useContext(DashboardWidgetCellContext)
    const title = loadedDefinition?.name
    useEffect(() => {
        setTitle(title || DEFAULT_TITLE)
    }, [title, setTitle])

    if (error) return <WidgetDefinitionError error={error}/>
    if (loading) return <LoadingContainer loading={true}/>
    if (!loadedDefinition) return <WidgetDefinitionUnavailable/>

    // The definition may have changed since this cell was configured
    const problems = checkVariableValues(loadedDefinition.variables, variables)
    if (problems.length > 0) {
        return (
            <ConfigurableWidgetNotice
                id="widget-configuration-notice"
                title="The configuration of this widget does not match its definition."
                problems={problems}
                description="Edit the dashboard to configure this widget."
            />
        )
    }

    // Only a single query ever runs: checked here, whatever was checked when the definition was published
    const check = checkQueryDocument(loadedDefinition.query)
    if (!check.ok) {
        return (
            <ConfigurableWidgetNotice
                id="widget-query-refused"
                type="error"
                title="The query of this widget was not run."
                description={check.message}
            />
        )
    }

    return <ConfigurableWidgetResult definition={loadedDefinition} values={variables}/>
}

/**
 * Runs the query of a definition and displays its result. Whoever renders this has checked the
 * query and the values.
 */
function ConfigurableWidgetResult({definition, values}) {

    const queryVariables = graphQLVariables(definition.variables, values)

    const {data, loading, error, finished} = useQuery(
        definition.query,
        {
            variables: queryVariables,
            deps: [definition.query, JSON.stringify(queryVariables)],
        }
    )

    if (error) {
        return (
            <ConfigurableWidgetNotice
                id="widget-query-error"
                type="error"
                title="The query of this widget failed."
                description={error}
            />
        )
    }

    return (
        <LoadingContainer loading={loading || !finished}>
            <PaddedContent>
                <ViewRenderer view={definition.view} data={data}/>
            </PaddedContent>
        </LoadingContainer>
    )
}
