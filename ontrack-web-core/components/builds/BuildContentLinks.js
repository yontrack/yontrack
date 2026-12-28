import {Button, Input, Skeleton, Typography} from "antd";
import {useEffect, useState} from "react";
import {FaSearch} from "react-icons/fa";
import ProjectLink from "@components/projects/ProjectLink";
import BuildLink from "@components/builds/BuildLink";
import PromotionRun from "@components/promotionRuns/PromotionRun";
import {useQuery} from "@components/services/GraphQL";

const FIRST_PAGE = {offset: 0, size: 10}

/**
 * One block of the *Build links* section of the build page (#2307): the dependencies or the consumers
 * of the build (#2131), as a light list - the project, the qualifier, and the linked build with its
 * promotions - with a project filter and a "Load more" button.
 *
 * @param build Build of the page
 * @param id Identifier of the block, also its test ID
 * @param title Title of the block
 * @param description Short explanation next to the title
 * @param fieldName GraphQL field of the links (`usingQualified` or `usedByQualified`)
 * @param emptyText Text shown when there is no link
 * @param onCount Called with the total number of links, once known
 */
export default function BuildContentLinks({build, id, title, description, fieldName, emptyText = "No link.", onCount}) {

    const [pagination, setPagination] = useState(FIRST_PAGE)

    const [pageInfo, setPageInfo] = useState({
        nextPage: null,
    })

    const [links, setLinks] = useState([])
    const [projectFilter, setProjectFilter] = useState(null)

    const {data, loading} = useQuery(
        `
                query GetBuildLinks(
                    $id: Int!,
                    $offset: Int!,
                    $size: Int!,
                    $projectName: String,
                ) {
                    build(id: $id) {
                        ${fieldName}(offset: $offset, size: $size, project: $projectName, projectFragment: true) {
                            pageInfo {
                                totalSize
                                nextPage {
                                    offset
                                    size
                                }
                            }
                            pageItems {
                                qualifier
                                build {
                                    id
                                    name
                                    releaseProperty {
                                        value
                                    }
                                    branch {
                                        id
                                        name
                                        project {
                                            id
                                            name
                                        }
                                    }
                                    promotionRuns(lastPerLevel: true) {
                                        id
                                        creation {
                                            time
                                        }
                                        promotionLevel {
                                            id
                                            name
                                            description
                                            image
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            `,
        {
            variables: {
                id: Number(build.id),
                offset: pagination.offset,
                size: pagination.size,
                projectName: projectFilter,
            },
            initialData: {},
            deps: [pagination, id, projectFilter],
        }
    )

    useEffect(() => {
        if (data && data.build && data.build[fieldName]) {
            const page = data.build[fieldName]
            setPageInfo(page.pageInfo)
            if (pagination.offset > 0) {
                setLinks((links) => [...links, ...page.pageItems])
            } else {
                setLinks(page.pageItems)
            }
            if (onCount) {
                onCount(page.pageInfo?.totalSize)
            }
        }
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [data, fieldName])

    const onLoadMore = () => {
        if (pageInfo.nextPage) {
            setPagination(pageInfo.nextPage)
        }
    }

    const onProjectFilter = (value) => {
        setPagination(FIRST_PAGE)
        setProjectFilter(value ? value : null)
    }

    const total = pageInfo?.totalSize
    const firstLoad = loading && pagination.offset === 0

    return (
        <div id={id} data-testid={id} className="ot-build-links-block">
            <div className="ot-build-links-head">
                <h3 className="ot-build-subblock-title">
                    {title}
                    {
                        total !== undefined && total !== null &&
                        <span className="ot-build-section-count" data-testid={`${id}-count`}>{total}</span>
                    }
                    {
                        description &&
                        <span className="ot-build-links-description">{description}</span>
                    }
                </h3>
                <Input.Search
                    size="small"
                    className="ot-build-links-filter"
                    placeholder="Project filter"
                    aria-label={`Filter the ${title.toLowerCase()} by project`}
                    allowClear
                    onSearch={onProjectFilter}
                />
            </div>
            <Skeleton active loading={firstLoad} paragraph={{rows: 2}} title={false}>
                {
                    links.length === 0 ?
                        <Typography.Text type="secondary" data-testid={`${id}-empty`}>
                            {projectFilter ? "No link for this project filter." : emptyText}
                        </Typography.Text> :
                        <ul className="ot-build-links-list">
                            {
                                links.map(link =>
                                    <li
                                        key={`${link.build.id}-${link.qualifier ?? ''}`}
                                        className="ot-build-links-item"
                                        data-testid={`${id}-item-${link.build.id}`}
                                    >
                                        <ProjectLink
                                            project={link.build.branch.project}
                                            className="ot-build-links-project"
                                        />
                                        {
                                            link.qualifier &&
                                            <span className="ot-build-links-qualifier" title="Qualifier">
                                                {link.qualifier}
                                            </span>
                                        }
                                        <span className="ot-build-mono">
                                            <BuildLink build={link.build}/>
                                        </span>
                                        {
                                            link.build.promotionRuns?.length > 0 ?
                                                <span className="ot-build-links-promotions">
                                                    {
                                                        link.build.promotionRuns.map(promotionRun =>
                                                            <PromotionRun
                                                                key={promotionRun.id}
                                                                promotionRun={promotionRun}
                                                                size={16}
                                                            />
                                                        )
                                                    }
                                                </span> :
                                                <Typography.Text type="secondary" className="ot-build-links-none">
                                                    no promotion
                                                </Typography.Text>
                                        }
                                    </li>
                                )
                            }
                        </ul>
                }
                {
                    pageInfo?.nextPage &&
                    <Button
                        size="small"
                        className="ot-build-links-more"
                        icon={<FaSearch/>}
                        loading={loading && pagination.offset > 0}
                        onClick={onLoadMore}
                        data-testid={`${id}-more`}
                    >
                        Load more...
                    </Button>
                }
            </Skeleton>
        </div>
    )
}
