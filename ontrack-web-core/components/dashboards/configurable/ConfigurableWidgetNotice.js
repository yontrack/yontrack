import {Alert} from "antd";
import PaddedContent from "@components/common/PaddedContent";

/**
 * What a configurable widget displays in place of a result: a notice, never a failure of the
 * dashboard.
 *
 * @param id Test ID of the notice
 * @param type Type of the alert, a warning by default
 * @param title What is wrong
 * @param problems Details, one per line
 * @param description What to do about it
 */
export default function ConfigurableWidgetNotice({id, type = "warning", title, problems, description}) {
    return (
        <PaddedContent>
            <Alert
                data-testid={id}
                type={type}
                showIcon
                title={title}
                description={
                    (problems?.length > 0 || description) &&
                    <>
                        {
                            problems?.length > 0 &&
                            <ul style={{paddingLeft: '1.2em', margin: 0}}>
                                {problems.map((problem, index) => <li key={index}>{problem}</li>)}
                            </ul>
                        }
                        {description}
                    </>
                }
            />
        </PaddedContent>
    )
}

/**
 * The definition of the widget no longer exists, or whoever looks at the dashboard cannot see it.
 */
export function WidgetDefinitionUnavailable() {
    return (
        <ConfigurableWidgetNotice
            id="widget-definition-unavailable"
            title="The definition of this widget no longer exists, or you cannot see it."
            description="Edit the dashboard to remove this widget."
        />
    )
}

/**
 * The definition of the widget could not be loaded: nothing is known about it.
 */
export function WidgetDefinitionError({error}) {
    return (
        <ConfigurableWidgetNotice
            id="widget-definition-error"
            type="error"
            title="The definition of this widget could not be loaded."
            description={error}
        />
    )
}
