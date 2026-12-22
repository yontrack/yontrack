import BuildBox from "@components/builds/BuildBox";
import {Button, Col, Popover, Row, Space, Spin, Typography} from "antd";
import Table from "@components/common/table/Table";
import {FaCheckSquare, FaEyeSlash, FaSearch, FaSquare} from "react-icons/fa";
import RangeSelector from "@components/common/RangeSelector";
import {useRouter} from "next/router";
import BuildFilterDropdown from "@components/branches/filters/builds/BuildFilterDropdown";
import ValidationStampFilterDropdown from "@components/branches/filters/validationStamps/ValidationStampFilterDropdown";
import ValidationStampHeader from "@components/branches/ValidationStampHeader";
import ValidationRunCell from "@components/branches/ValidationRunCell";
import {useContext, useLayoutEffect, useState} from "react";
import {flushSync} from "react-dom";
import ValidationGroups from "@components/validationRuns/ValidationGroups";
import {ValidationStampFilterContext} from "@components/branches/filters/validationStamps/ValidationStampFilterContext";
import {gql} from "graphql-request";
import {buildUri, scmChangeLogUri} from "@components/common/Links";
import EntityNotificationsBadge from "@components/extension/notifications/EntityNotificationsBadge";
import PromotionRunStep from "@components/promotionRuns/PromotionRunStep";
import NotGrantedPromotionStep from "@components/branches/NotGrantedPromotionStep";
import {promotionMedals} from "@components/branches/promotionMedals";
import {useQuery} from "@components/services/GraphQL";
import AssistedBadge from "@components/extension/scm/assistants/AssistedBadge";
import ActorBadge from "@components/common/actors/ActorBadge";
import {AutoRefreshButton} from "@components/common/AutoRefresh";
import {isRowSelectionClick} from "@components/branches/buildRowSelection";

const {Column} = Table;

/**
 * @param branch Target branch
 * @param builds List of builds to display
 * @param loadingBuilds Build loading indicator
 * @param pageInfo Page info for the builds
 * @param onLoadMore Callback when wanting to get more builds
 * @param rangeSelection Callback for the range selection
 * @param validationStamps List of validation stamps
 * @param promotionLevels List of promotion levels of the branch, in the branch's order
 * @param loadingValidationStamps Validation stamps loading indicator
 * @param notGrantedMedals Whether a build gets a medal for each auto-promoted level it does not have yet
 * @param onChange Callback when builds, runs, statuses, etc. need to be reloaded after a user action
 * @param selectedBuildFilter Currently selected build filter (can be undefined)
 */
export default function BranchBuilds({
                                         branch,
                                         builds,
                                         loadingBuilds,
                                         pageInfo,
                                         onLoadMore,
                                         rangeSelection,
                                         validationStamps,
                                         promotionLevels,
                                         notGrantedMedals,
                                         onChange,
                                         selectedBuildFilter,
                                         onSelectedBuildFilter,
                                         onPermalinkBuildFilter,
                                     }) {

    const router = useRouter()
    const vsfContext = useContext(ValidationStampFilterContext)

    const {data: scmChangeLogEnabled} = useQuery(
        gql`
            query BranchScmInfo($id: Int!) {
                branch(id: $id) {
                    scmBranchInfo {
                        changeLogs
                    }
                }
            }
        `,
        {
            variables: {id: Number(branch.id)},
            condition: branch,
            dataFn: data => data.branch.scmBranchInfo?.changeLogs,
        }
    )

    const onChangeLog = () => {
        if (scmChangeLogEnabled && rangeSelection.isComplete()) {
            const [from, to] = rangeSelection.selection
            router.push(scmChangeLogUri(from, to))
        }
    }

    // The toolbar is the title of the first column, spanning the three leading ones. A sticky
    // header is a table of its own, whose columns take their widths from the body (#1932), and
    // the body knows nothing of a header cell spanning three of its columns: a toolbar wider than
    // them would push the whole header out of line with the rows. The build column makes room for
    // it instead, with a spacer as its title - which only the hidden row antd measures the columns
    // from renders, its header cell being spanned over - as wide as the toolbar needs beyond the
    // two columns around it.
    // The measured copy of a title loses its ref, so only the real toolbar is observed.
    // The width is applied before the browser paints (#2190): set from the observer's callback, a
    // state update is only rendered after the frame it was measured in. Every cell growing or
    // shrinking - a medal, a badge arriving - was then painted for one frame with the spacer of
    // before, the whole matrix out of place, and snapped back on the next: the matrix flickered.
    const [container, setContainer] = useState(null)
    const [toolbar, setToolbar] = useState(null)
    const [spacerWidth, setSpacerWidth] = useState(0)
    useLayoutEffect(() => {
        if (container && toolbar) {
            const width = element => element.getBoundingClientRect().width
            // The first row of builds, past antd's hidden measure row
            const cells = container.querySelector('tbody tr:not([aria-hidden])')?.cells
            // No build, no row to line up with - only antd's placeholder, spanning every column
            if (!cells || cells.length < 3) {
                setSpacerWidth(0)
                return
            }
            const around = [cells[0], cells[2]]
            const observer = new ResizeObserver(() => flushSync(() => setSpacerWidth(Math.max(0, Math.ceil(
                width(toolbar) - around.reduce((total, cell) => total + width(cell), 0)
            )))))
            observer.observe(toolbar)
            around.forEach(cell => observer.observe(cell))
            return () => observer.disconnect()
        }
        // Whatever re-renders the rows or the columns: the cells observed may be new ones
    }, [container, toolbar, builds, validationStamps, vsfContext])

    // Preferences for the display (filters, options...)

    return (
        <>
            <Space ref={setContainer} className="ot-line" orientation="vertical" size={8}>
                <Table
                    data-testid="branch-builds"
                    className={
                        vsfContext.inlineEdition ? "ot-validation-stamp-filter-edition" : undefined
                    }
                    size="small"
                    dataSource={builds}
                    // Clicking the empty space of a row selects its build, as its checkbox does (#2282)
                    rowClassName={build =>
                        !rangeSelection ? undefined :
                            rangeSelection.isSelected(build.id) ?
                                "ot-branch-build-row ot-branch-build-row-selected" :
                                "ot-branch-build-row"
                    }
                    onRow={build => ({
                        'data-testid': `branch-build-row-${build.id}`,
                        onClick: event => {
                            if (rangeSelection && isRowSelectionClick(event)) {
                                rangeSelection.select(build.id)
                            }
                        },
                    })}
                    footer={() => (
                        <>
                            <Space>
                                <Popover
                                    content={
                                        (pageInfo && pageInfo.nextPage) ?
                                            "There are more builds to be loaded" :
                                            "There are no more builds to be loaded"
                                    }
                                >
                                    <Button
                                        onClick={onLoadMore}
                                        disabled={!pageInfo || !pageInfo.nextPage || loadingBuilds}
                                    >
                                        <Space>
                                            {
                                                loadingBuilds ? <Spin size="small"/> : <FaSearch/>
                                            }
                                            <Typography.Text>Load more...</Typography.Text>
                                        </Space>
                                    </Button>
                                </Popover>
                            </Space>
                        </>
                    )}
                    pagination={false} // Pagination is managed by the "load more"
                    title={() => {
                        return vsfContext.inlineEdition && vsfContext.selectedFilter ?
                            <Row>
                                <Col span={24} align="right">
                                    <Space>
                                        <Button onClick={vsfContext.toggleAll}
                                                className="ot-validation-stamp-filter-edition">
                                            <Space>
                                                <FaCheckSquare/>
                                                <Typography.Text>
                                                    Select all for&nbsp;
                                                    <Typography.Text
                                                        strong>{vsfContext.selectedFilter.name}</Typography.Text>
                                                </Typography.Text>
                                            </Space>
                                        </Button>
                                        <Button onClick={vsfContext.toggleNone}
                                                className="ot-validation-stamp-filter-edition">
                                            <Space>
                                                <FaSquare/>
                                                <Typography.Text>
                                                    Select none for&nbsp;
                                                    <Typography.Text
                                                        strong>{vsfContext.selectedFilter.name}</Typography.Text>
                                                </Typography.Text>
                                            </Space>
                                        </Button>
                                        <Button className="ot-validation-stamp-filter-edition"
                                                onClick={vsfContext.stopInlineEdition}>
                                            <Space>
                                                <FaEyeSlash/>
                                                <Typography.Text>
                                                    <Typography.Text
                                                        strong>{vsfContext.selectedFilter.name}</Typography.Text>
                                                    &nbsp;done editing
                                                </Typography.Text>
                                            </Space>
                                        </Button>
                                    </Space>
                                </Col>
                            </Row> : undefined
                    }}
                    scroll={{ x: 'max-content' }}
                >
                    <Column
                        width="2em"
                        key="header"
                        colSpan={3}
                        align="left"
                        fixed="left"
                        title={
                            <Space ref={setToolbar} className="ot-branch-builds-toolbar">
                                {/* Build filter */}
                                <BuildFilterDropdown
                                    branch={branch}
                                    selectedBuildFilter={selectedBuildFilter}
                                    onSelectedBuildFilter={onSelectedBuildFilter}
                                    onPermalink={onPermalinkBuildFilter}
                                />
                                {/* Change log */}
                                {
                                    scmChangeLogEnabled &&
                                    <Popover
                                        title="Change log between two builds"
                                        content={
                                            (!rangeSelection || !rangeSelection.isComplete()) &&
                                            <Typography.Text disabled>
                                                Select two builds in order to get their change log
                                            </Typography.Text>
                                        }
                                    >
                                        <Button
                                            disabled={!rangeSelection || !rangeSelection.isComplete()}
                                            onClick={onChangeLog}
                                        >
                                            <Space>
                                                <Typography.Text>Change log</Typography.Text>
                                            </Space>
                                        </Button>
                                    </Popover>
                                }
                                {/* VS filter */}
                                <ValidationStampFilterDropdown
                                    branch={branch}
                                />
                                {/* Auto refresh, shared by the content views of the branch */}
                                <AutoRefreshButton/>
                                {/* Loading indicator */}
                                {
                                    loadingBuilds &&
                                    <Popover content="Loading builds...">
                                        <Spin/>
                                    </Popover>
                                }
                            </Space>
                        }
                        render={(_, build) =>
                            <RangeSelector
                                id={build.id}
                                title="Select this build as a boundary for a change log."
                                rangeSelection={rangeSelection}
                            />
                        }
                    />
                    <Column
                        key="build"
                        fixed="left"
                        colSpan={0} // Header managed by the "header" column
                        title={<div style={{width: spacerWidth}}/>}
                        render={(_, build) =>
                            <BuildBox build={build} displayDecorations={true}>
                                {/* Whether an agent wrote its commits, and whether an agent created it (#2032) */}
                                <AssistedBadge
                                    assistedChange={build.assistedChange}
                                    testId={`build-assisted-${build.id}`}
                                />
                                <ActorBadge
                                    signature={build.creation}
                                    prefix="by"
                                    hideHuman={true}
                                    testId={`build-actor-${build.id}`}
                                />
                                <EntityNotificationsBadge
                                    entityType="BUILD"
                                    entityId={build.id}
                                    href={buildUri(build)}
                                />
                            </BuildBox>
                        }
                    />
                    <Column
                        key="promotions"
                        fixed="left"
                        colSpan={0} // Header managed by the "header" column
                        render={(_, build) =>
                            <Space size={8}>
                                {
                                    promotionMedals({
                                        promotionLevels,
                                        promotionRuns: build.promotionRuns,
                                        notGrantedMedals,
                                        notGrantedPromotions: build.notGrantedPromotions,
                                    }).map(({key, run, promotionLevel, state}) => run ?
                                        <PromotionRunStep key={key} run={run}/> :
                                        <NotGrantedPromotionStep
                                            key={key}
                                            build={build}
                                            promotionLevel={promotionLevel}
                                            state={state}
                                        />
                                    )
                                }
                            </Space>
                        }
                    />
                    {/* One column per validation stamp */}
                    {
                        validationStamps
                            .filter(validationStamp => {
                                // If we are in inline edition mode, we display ALL the validation stamps
                                if (vsfContext.inlineEdition) {
                                    return true
                                }
                                // If a filter is selected, we use only this filter
                                else if (vsfContext.selectedFilter) {
                                    // Checking the filter
                                    return vsfContext.selectedFilter.vsNames.indexOf(validationStamp.name) >= 0
                                }
                                    // If grouping is selected, we keep only the validation stamps which are
                                // part of the current filter
                                else {
                                    return !vsfContext.grouping
                                }
                            })
                            .map(validationStamp => (
                                <Column
                                    key={validationStamp.name}
                                    className="ot-validation-stamp"
                                    title={
                                        <>
                                            <ValidationStampHeader
                                                key={validationStamp.id}
                                                validationStamp={validationStamp}
                                                selectable={vsfContext.inlineEdition}
                                                tooltip={
                                                    vsfContext.inlineEdition && vsfContext.selectedFilter ?
                                                        `Select/unselect this "${validationStamp.name}" validation to add/remove it from the "${vsfContext.selectedFilter.name}" filter` :
                                                        undefined
                                                }
                                                selected={
                                                    vsfContext.selectedFilter && vsfContext.selectedFilter.vsNames.indexOf(validationStamp.name) >= 0
                                                }
                                                onSelect={() => vsfContext.toggleValidationStamp(validationStamp)}
                                            />
                                        </>
                                    }
                                    render={(_, build) =>
                                        <ValidationRunCell
                                            build={build}
                                            validationStamp={validationStamp}
                                            onChange={onChange}
                                        />
                                    }
                                />
                            ))
                    }
                    {/* Grouping per validation status */}
                    {
                        !vsfContext.inlineEdition && vsfContext.grouping && <Column
                            key="groups"
                            render={(_, build) =>
                                <ValidationGroups build={build} onChange={onChange}/>
                            }
                        />
                    }
                    {/*
                        Takes whatever width the page has beyond the columns, so that every other
                        column keeps the width of its content (#2108). Stretched, each stamp column
                        got a fractional width, which the sticky header only copies again when it
                        changes by a whole pixel: the stale fractions added up from one stamp
                        header to the next, out of line with their runs.
                    */}
                    <Column key="filler" width="100%"/>
                </Table>
            </Space>
        </>
    )
}