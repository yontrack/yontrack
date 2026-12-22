import {gql} from "graphql-request";
import {useQuery} from "@components/services/GraphQL";

/**
 * The JSON schema of the views (`widgetViewSchema`), aggregated from every registered block: what
 * the Blocks tab generates its forms from, and the View tab completes with.
 *
 * @return The schema, `null` while it loads or when it could not be loaded
 */
export default function useWidgetViewSchema() {
    const {data} = useQuery(
        gql`
            query WidgetViewSchema {
                widgetViewSchema
            }
        `,
        {
            initialData: null,
            dataFn: data => data?.widgetViewSchema ?? null,
        }
    )
    return data
}
