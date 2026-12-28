import React, {useContext, useEffect, useState} from "react";
import {gql} from "graphql-request";
import {Button, Input, Segmented, Space, Typography} from "antd";
import {FaGavel, FaSearch} from "react-icons/fa";
import {EventsContext, useEventForRefresh} from "@components/common/EventsContext";
import {BUILD_VALIDATED} from "@components/builds/buildEvents";
import BuildValidateAction from "@components/builds/BuildValidateAction";
import {isAuthorized} from "@components/common/authorizations";
import {useQuery} from "@components/services/GraphQL";
import BuildSection from "@components/builds/page/BuildSection";
import ValidationRunSortingMode from "@components/validationRuns/ValidationRunSortingMode";
import ValidationStatusChips from "@components/builds/validations/ValidationStatusChips";
import ValidationsGroupedView from "@components/builds/validations/ValidationsGroupedView";
import ValidationsTableView from "@components/builds/validations/ValidationsTableView";
import ValidationsStampView from "@components/builds/validations/ValidationsStampView";
import {
    GROUPED_VIEW,
    STAMP_VIEW,
    stampFilterVariable,
    TABLE_VIEW,
    totalRuns,
} from "@components/builds/validations/validationStatusFilters";
import {getLocalBuildValidationsView, setLocalBuildValidationsView} from "@components/storage/local";

const SUMMARY_QUERY = gql`
    query BuildValidationStatusSummary($buildId: Int!, $validationStampFilter: String) {
        build(id: $buildId) {
            validationStatusSummary(validationStampFilter: $validationStampFilter) {
                statuses {
                    statusID {
                        id
                        name
                        passed
                    }
                    count
                }
                notRunCount
            }
        }
    }
`

const viewOptions = [
    {label: 'By status', value: GROUPED_VIEW},
    {label: 'By stamp', value: STAMP_VIEW},
    {label: 'Table', value: TABLE_VIEW},
]

/**
 * Delay between the last key typed in the stamp filter and the queries it filters.
 */
export const STAMP_FILTER_DEBOUNCE_MS = 300

/**
 * The Validations section of the build page (#2307).
 *
 * Its head holds the status quick filters, built from `Build.validationStatusSummary`, the choice
 * of view - grouped by status (default), one row per stamp (#2312) or the `ValidationRunTable` -
 * remembered per browser, and *Validate*. The quick filters - the statuses and a text on the stamp
 * names, case-insensitive - apply to all the views. The text is kept for the page only, and *All* leaves it alone.
 *
 * Everything reloads on `BUILD_VALIDATED`: a new run, or a run whose status has changed.
 */
export default function BuildContentValidations({build}) {

    const eventsContext = useContext(EventsContext)

    // Local reload, only used outside any events provider, where nothing is ever fired
    const [localReloads, setLocalReloads] = useState(0)
    const eventReloads = useEventForRefresh(BUILD_VALIDATED)
    const reloadCount = localReloads + eventReloads

    const hasEvents = !!eventsContext.fireEvent

    /*
     * A run changing status changes the build's readiness as much as a new run does: the event
     * tells the other sections, and this one through its own subscription. A new run is announced
     * by the validation dialog itself.
     */
    const onStatusChanged = () => {
        if (hasEvents) {
            eventsContext.fireEvent(BUILD_VALIDATED, {buildId: build.id})
        } else {
            setLocalReloads(it => it + 1)
        }
    }
    const onValidation = hasEvents ? undefined : () => setLocalReloads(it => it + 1)

    // View, as this browser last left it - read once mounted, the storage being client-side only
    const [view, setView] = useState(GROUPED_VIEW)
    useEffect(() => {
        const stored = getLocalBuildValidationsView()
        if (stored) setView(stored)
    }, [])
    const onViewChange = (value) => {
        setView(value)
        setLocalBuildValidationsView(value)
    }

    // Quick filters, and the page of the table, back to the first one when they change
    const [selected, setSelected] = useState([])
    const [tablePage, setTablePage] = useState(1)
    const onSelectedChange = (value) => {
        setSelected(value)
        setTablePage(1)
    }

    // Stamp filter: the text as typed, and as the queries use it, once typing has paused
    const [stampText, setStampText] = useState('')
    const [stampFilter, setStampFilter] = useState(null)
    useEffect(() => {
        const timeout = setTimeout(() => {
            const value = stampFilterVariable(stampText)
            if (value !== stampFilter) {
                setStampFilter(value)
                setTablePage(1)
            }
        }, STAMP_FILTER_DEBOUNCE_MS)
        return () => clearTimeout(timeout)
    }, [stampText, stampFilter])

    // Sorting of the table view
    const [sortingMode, setSortingMode] = useState("ID")
    const onSortingModeChanged = (value) => {
        setSortingMode(value)
        setTablePage(1)
    }

    const {data: summary, finished} = useQuery(SUMMARY_QUERY, {
        variables: {buildId: Number(build.id), validationStampFilter: stampFilter},
        deps: [build.id, stampFilter, reloadCount],
        dataFn: data => data.build.validationStatusSummary,
    })

    return (
        <BuildSection
            id="validations"
            title="Validations"
            count={summary ? totalRuns(summary) : undefined}
            // Only the first load: a reload must not unmount the groups, nor close their popovers
            loading={!finished && !summary}
            extra={
                <div className="ot-build-vheader">
                    <ValidationStatusChips summary={summary} selected={selected} onChange={onSelectedChange}/>
                    <Input
                        className="ot-build-vstamp-filter"
                        size="small"
                        allowClear
                        prefix={<FaSearch aria-hidden="true"/>}
                        placeholder="Filter by stamp"
                        aria-label="Filter by validation stamp name"
                        value={stampText}
                        onChange={e => setStampText(e.target.value)}
                        data-testid="build-validations-stamp-filter"
                    />
                    {
                        // Only the table is sorted: the groups list their runs from the newest
                        view === TABLE_VIEW &&
                        <Space size={4} className="ot-build-vsort" data-testid="build-validations-sort">
                            <Typography.Text type="secondary">Sort:</Typography.Text>
                            <ValidationRunSortingMode value={sortingMode} onChange={onSortingModeChanged}/>
                        </Space>
                    }
                    <Segmented
                        size="small"
                        options={viewOptions}
                        value={view}
                        onChange={onViewChange}
                        aria-label="View mode"
                        data-testid="build-validations-view"
                    />
                    {
                        isAuthorized(build, 'build', 'validate') &&
                        <BuildValidateAction build={build} onValidation={onValidation}>
                            <Button size="small">
                                <Space>
                                    <FaGavel/>
                                    <Typography.Text>Validate</Typography.Text>
                                </Space>
                            </Button>
                        </BuildValidateAction>
                    }
                </div>
            }
        >
            <div className="ot-build-validations">
                {/* The filters are in the head of the section, the body starts with the runs */}
                {
                    view === TABLE_VIEW &&
                    <ValidationsTableView
                        build={build}
                        selected={selected}
                        stampFilter={stampFilter}
                        sortingMode={sortingMode}
                        page={tablePage}
                        onPageChange={setTablePage}
                        reloadCount={reloadCount}
                        onStatusChanged={onStatusChanged}
                    />
                }
                {
                    view === STAMP_VIEW &&
                    <ValidationsStampView
                        build={build}
                        selected={selected}
                        stampFilter={stampFilter}
                        reloadCount={reloadCount}
                        onStatusChanged={onStatusChanged}
                    />
                }
                {
                    view === GROUPED_VIEW &&
                    <ValidationsGroupedView
                        build={build}
                        summary={summary}
                        selected={selected}
                        stampFilter={stampFilter}
                        reloadCount={reloadCount}
                        onStatusChanged={onStatusChanged}
                    />
                }
            </div>
        </BuildSection>
    )
}
