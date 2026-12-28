import {Typography} from "antd";
import {FaRegCircle} from "react-icons/fa";
import ValidationRunStatusIcon from "@components/validationRuns/ValidationRunStatusIcon";
import ValidationGroupFrame from "@components/builds/validations/ValidationGroupFrame";
import ValidationStatusGroupRuns from "@components/builds/validations/ValidationStatusGroupRuns";
import ValidationNotRunStamps from "@components/builds/validations/ValidationNotRunStamps";
import {
    isGroupCollapsedByDefault,
    isShown,
    NOT_RUN,
    orderStatusGroups,
    stampFilterVariable,
} from "@components/builds/validations/validationStatusFilters";

/**
 * The grouped view of the Validations section (#2307): one group per status present on the build,
 * failures first and `PASSED` last and collapsed, then the stamps without a run. Only the groups
 * selected by the quick filters are shown.
 *
 * @param build Build (`id` only)
 * @param summary `Build.validationStatusSummary`
 * @param selected Selected quick filters, empty for All
 * @param stampFilter Text filtering the stamps by name, case-insensitive (blank for none) - the
 * summary is expected to be filtered the same way
 * @param reloadCount Bumped to load the groups again
 * @param onStatusChanged Called once the status of a run has changed
 */
export default function ValidationsGroupedView({build, summary, selected, stampFilter, reloadCount, onStatusChanged}) {

    const groups = orderStatusGroups(summary?.statuses).filter(it => isShown(selected, it.statusID.id))
    const notRunCount = summary?.notRunCount ?? 0
    const showNotRun = notRunCount > 0 && isShown(selected, NOT_RUN)

    if (groups.length === 0 && !showNotRun) {
        const filter = stampFilterVariable(stampFilter)
        return <Typography.Text type="secondary" data-testid="build-validations-empty">
            {
                filter ?
                    `No validation matches \u201c${filter}\u201d` :
                    (selected.length === 0 ? 'No validation.' : 'No validation with the selected statuses.')
            }
        </Typography.Text>
    }

    return (
        <div className="ot-build-vgroups" data-testid="build-validations-grouped">
            {
                groups.map(({statusID, count}) => (
                    <ValidationGroupFrame
                        key={statusID.id}
                        groupKey={statusID.id}
                        icon={<ValidationRunStatusIcon statusID={statusID} variant="inline" decorative/>}
                        name={statusID.name}
                        count={count}
                        defaultCollapsed={isGroupCollapsedByDefault(statusID.id)}
                    >
                        <ValidationStatusGroupRuns
                            build={build}
                            statusId={statusID.id}
                            stampFilter={stampFilter}
                            reloadCount={reloadCount}
                            onStatusChanged={onStatusChanged}
                        />
                    </ValidationGroupFrame>
                ))
            }
            {
                showNotRun &&
                <ValidationGroupFrame
                    groupKey={NOT_RUN}
                    icon={<FaRegCircle aria-hidden="true"/>}
                    name="Not run"
                    count={notRunCount}
                >
                    <ValidationNotRunStamps build={build} stampFilter={stampFilter} reloadCount={reloadCount}/>
                </ValidationGroupFrame>
            }
        </div>
    )
}
