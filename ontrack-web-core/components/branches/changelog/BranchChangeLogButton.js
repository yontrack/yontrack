import {useState} from "react";
import {useRouter} from "next/router";
import {Button, Dropdown, message, Popover, Space, Spin, Typography} from "antd";
import {FaCaretDown, FaChevronLeft, FaFilter, FaPlus} from "react-icons/fa";
import {gql} from "graphql-request";
import {callGraphQL, useQuery} from "@components/services/GraphQL";
import {scmChangeLogUri} from "@components/common/Links";
import {PromotionLevelImage} from "@components/promotionLevels/PromotionLevelImage";
import TimestampText from "@components/common/TimestampText";
import FormDialog, {useFormDialog} from "@components/form/FormDialog";
import {StandardBuildFilterFields} from "@components/framework/build-filter/net.nemerosa.ontrack.service.StandardBuildFilterProvider";
import {singleBuildCriteria} from "@components/framework/build-filter/singleBuildFilter";
import {
    BUILD_BEFORE_FIELDS,
    changesSinceEntries,
    changesSinceQuery,
    distanceText,
    NONE_BEFORE,
    resolvedEntries,
} from "@components/branches/changelog/changesSinceModel";
import {clickPopoverClassNames} from "@components/common/clickPopover";

const BRANCH_QUERY = gql`
    query ChangesSinceBranch($id: Int!) {
        branch(id: $id) {
            id
            promotionLevels {
                id
                name
                image
            }
            buildFilterResources {
                type
                name
                error
                data
            }
        }
    }
`

const NEW_FILTER_QUERY = gql`
    query ChangesSinceNewFilter($id: Int!, $filter: StandardBuildFilter!) {
        build(id: $id) {
            lastBuildBefore(filter: $filter) {
                ${BUILD_BEFORE_FIELDS}
            }
        }
    }
`

const entryIcon = (entry) => {
    switch (entry.group) {
        case 'promotion':
            return <PromotionLevelImage promotionLevel={entry.promotionLevel} size={16}/>
        case 'filter':
            return <FaFilter/>
        default:
            return <FaChevronLeft/>
    }
}

const entryLabel = (entry, loading) =>
    <Space size={8} data-testid={`changes-since-${entry.key}`}>
        <Space orientation="vertical" size={0}>
            <Typography.Text disabled={!!entry.disabledReason}>{entry.label}</Typography.Text>
            <Typography.Text type="secondary" style={{fontSize: 12}}>
                {
                    entry.build ?
                        <>
                            {entry.build.displayName ?? entry.build.name}
                            {' · '}
                            <TimestampText value={entry.build.creation?.time} format="D MMM HH:mm"/>
                        </> :
                        (entry.disabledReason ?? (loading ? <Spin size="small"/> : ''))
                }
            </Typography.Text>
        </Space>
        {
            entry.build &&
            <Typography.Text type="secondary" style={{fontSize: 12}}>{distanceText(entry.distance)}</Typography.Text>
        }
    </Space>

/**
 * The Change log button of the branch page, shared by its views.
 *
 * - No build selected: disabled.
 * - Two builds selected: the change log between them.
 * - One build selected: a "Changes since" dropdown, whose entries - the previous build, the last
 *   build of each promotion level, the saved filters of the branch, or a filter typed for the
 *   occasion - each resolve to the last build before the selected one which they match. The
 *   entries are resolved when the dropdown opens, in one query.
 *
 * @param branch Branch being displayed, `{id}`
 * @param rangeSelection Range selection state, see `useRangeSelection`
 */
export default function BranchChangeLogButton({branch, rangeSelection}) {

    const router = useRouter()
    const [messageApi, contextHolder] = message.useMessage()
    // The build the menu was opened for: a change of selection closes it
    const [openFor, setOpenFor] = useState(undefined)

    const selection = rangeSelection?.selection ?? []
    const complete = !!rangeSelection?.isComplete()
    const single = selection.length === 1 ? selection[0] : undefined
    const open = single !== undefined && openFor === single
    const setOpen = (value) => setOpenFor(value ? single : undefined)

    const {data: entries} = useQuery(BRANCH_QUERY, {
        variables: {id: Number(branch.id)},
        condition: open,
        deps: [branch.id, open],
        dataFn: data => changesSinceEntries({
            promotionLevels: data.branch?.promotionLevels,
            buildFilterResources: data.branch?.buildFilterResources,
        }),
    })

    const resolution = entries ? changesSinceQuery(entries) : undefined
    const {data: resolved, loading, error} = useQuery(resolution?.query, {
        variables: {id: Number(single), ...resolution?.variables},
        condition: open && !!resolution,
        deps: [open, single, resolution?.query, JSON.stringify(resolution?.variables)],
        // Tagged with the build it was resolved for: until the answer for the selected build comes,
        // the one of a build selected before must not be offered
        dataFn: data => ({id: single, build: data.build}),
    })
    const current = resolved && single !== undefined && resolved.id === single ? resolved.build : undefined
    const resolving = !error && (loading || !current)

    const items = entries ? resolvedEntries(entries, resolution.aliases, current) : []

    const goTo = (from) => {
        setOpen(false)
        router.push(scmChangeLogUri(from, single))
    }

    const dialog = useFormDialog({
        init: (form) => form.resetFields(),
        onSuccess: async (values) => {
            const filter = singleBuildCriteria(values.data)
            const data = await callGraphQL({
                query: NEW_FILTER_QUERY,
                variables: {id: Number(single), filter},
            })
            const result = data.build?.lastBuildBefore
            if (result?.build) {
                goTo(result.build.id)
            } else {
                messageApi.warning(result?.error ?? `No build matches this filter: ${NONE_BEFORE}.`)
            }
        },
    })

    const menuItem = (entry) => ({
        key: entry.key,
        icon: entryIcon(entry),
        disabled: !entry.build,
        label: entryLabel(entry, resolving),
        onClick: () => entry.build && goTo(entry.build.id),
    })

    const menuItems = [
        ...(error ? [{
            key: 'error',
            disabled: true,
            label: <Typography.Text type="danger" data-testid="changes-since-error">{error}</Typography.Text>,
        }] : []),
        ...items.filter(it => it.group === 'previous').map(menuItem),
    ]
    const promotions = items.filter(it => it.group === 'promotion')
    if (promotions.length > 0) {
        menuItems.push({type: 'divider'}, ...promotions.map(menuItem))
    }
    menuItems.push({type: 'divider'}, {
        type: 'group',
        key: 'filters',
        label: "Filters",
        children: [
            ...items.filter(it => it.group === 'filter').map(menuItem),
            {
                key: 'new',
                icon: <FaPlus/>,
                label: <span data-testid="changes-since-new">New filter…</span>,
                onClick: () => {
                    setOpen(false)
                    dialog.start({})
                },
            },
        ],
    })

    if (single) {
        return (
            <>
                {contextHolder}
                <Dropdown
                    open={open}
                    onOpenChange={(value, info) => {
                        if (info?.source !== 'menu') setOpen(value)
                    }}
                    trigger={['click']}
                    classNames={clickPopoverClassNames}
                    menu={{items: entries ? menuItems : [{key: 'loading', disabled: true, label: <Spin size="small"/>}]}}
                >
                    <Button data-testid="branch-change-log-since" aria-haspopup="menu" aria-expanded={open}>
                        <Space size={4}>
                            <Typography.Text>Changes since</Typography.Text>
                            <FaCaretDown/>
                        </Space>
                    </Button>
                </Dropdown>
                <FormDialog id="changes-since-filter-form" dialog={dialog} width={720}
                            header={<Typography.Title level={4}>Changes since the last build matching</Typography.Title>}>
                    {
                        dialog.open &&
                        <StandardBuildFilterFields branch={branch} singleBuild={true}/>
                    }
                </FormDialog>
            </>
        )
    }

    return (
        <Popover
            title="Change log between two builds"
            content={
                !complete &&
                <Typography.Text disabled>
                    Select two builds to get their change log, or one build to get its changes since
                    a reference build
                </Typography.Text>
            }
        >
            <Button
                data-testid="branch-change-log"
                disabled={!complete}
                onClick={() => {
                    if (complete) {
                        const [from, to] = selection
                        router.push(scmChangeLogUri(from, to))
                    }
                }}
            >
                <Typography.Text>Change log</Typography.Text>
            </Button>
        </Popover>
    )
}
