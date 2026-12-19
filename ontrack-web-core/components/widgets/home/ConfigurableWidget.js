import {useContext, useEffect} from "react";
import {DashboardWidgetCellContext} from "@components/dashboards/DashboardWidgetCellContextProvider";
import LoadingContainer from "@components/common/LoadingContainer";
import PaddedContent from "@components/common/PaddedContent";
import ViewRenderer from "@components/dashboards/view/ViewRenderer";
import useWidgetDefinition from "@components/dashboards/configurable/useWidgetDefinition";
import useWidgetDefinitionResult from "@components/dashboards/configurable/useWidgetDefinitionResult";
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

    // Checks the values and the document, then runs the query: nothing runs without a definition
    const result = useWidgetDefinitionResult(loadedDefinition, variables)

    if (error) return <WidgetDefinitionError error={error}/>
    if (loading) return <LoadingContainer loading={true}/>
    if (!loadedDefinition) return <WidgetDefinitionUnavailable/>

    switch (result.status) {
        // The definition may have changed since this cell was configured
        case 'configuration':
            return (
                <ConfigurableWidgetNotice
                    id="widget-configuration-notice"
                    title="The configuration of this widget does not match its definition."
                    problems={result.problems}
                    description="Edit the dashboard to configure this widget."
                />
            )
        // Only a single query ever runs, whatever was checked when the definition was published
        case 'refused':
            return (
                <ConfigurableWidgetNotice
                    id="widget-query-refused"
                    type="error"
                    title="The query of this widget was not run."
                    description={result.message}
                />
            )
        case 'error':
            return (
                <ConfigurableWidgetNotice
                    id="widget-query-error"
                    type="error"
                    title="The query of this widget failed."
                    description={result.message}
                />
            )
        default:
            return (
                <LoadingContainer loading={result.status === 'loading'}>
                    <PaddedContent>
                        <ViewRenderer view={loadedDefinition.view} data={result.data}/>
                    </PaddedContent>
                </LoadingContainer>
            )
    }
}
