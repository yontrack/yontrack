import {gql} from "graphql-request";
import {useQuery} from "@components/services/GraphQL";
import ValidationRunData from "@components/framework/validation-run-data/ValidationRunData";
import {findingsTotal, RUN_DATA_CARD} from "@components/framework/validation-run-data/runDataModel";
import {FINDINGS_VALIDATION_DATA_TYPE} from "@components/extension/findings/findingsModel";

/**
 * Loads the data of the latest run of a cell, for the Run data section of the hover card (#2279).
 * Queried only once the card is asked for: the build matrix does not load the data of its runs.
 *
 * @return `{runData, finished}` - `runData` is `{descriptor: {id}, data}`, `null` for a run
 *   without data
 */
export const useValidationRunCellRunData = ({run, condition}) => {
    const {data, finished} = useQuery(
        gql`
            query ValidationRunCellRunData($id: Int!) {
                validationRuns(id: $id) {
                    id
                    data {
                        descriptor {
                            id
                        }
                        data
                    }
                }
            }
        `,
        {
            variables: {id: Number(run.id)},
            condition,
            deps: [run.id, run.lastStatus.statusID.id, run.lastStatus.creation.time],
            dataFn: data => data.validationRuns[0]?.data ?? null,
        }
    )
    return {runData: data, finished}
}

/**
 * Number of findings reported by a run, `null` for a run which is not a scan with data.
 */
export const runDataFindingsCount = (runData) =>
    runData?.descriptor?.id === FINDINGS_VALIDATION_DATA_TYPE && runData.data ?
        findingsTotal(runData.data) :
        null

/**
 * Run data: the data of the run, in the card form of its type, its thresholds drawn from the
 * config of the stamp. Not drawn for a run without data.
 */
export function RunDataSection({validationStamp, runData}) {
    if (!runData) return null
    return (
        <div data-testid="validation-run-cell-card-run-data">
            <ValidationRunData data={runData} size={RUN_DATA_CARD} dataType={validationStamp.dataType}/>
        </div>
    )
}
