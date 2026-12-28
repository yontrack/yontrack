import React, {useState} from "react";
import {useQuery} from "@components/services/GraphQL";
import {useEventsForRefresh} from "@components/common/EventsContext";
import {BUILD_PROMOTED, BUILD_VALIDATED} from "@components/builds/buildEvents";
import {gqlSignatureActorFields} from "@components/common/actors/actors";
import BuildSection from "@components/builds/page/BuildSection";
import BuildPromotionRow from "@components/builds/promotions/BuildPromotionRow";
import {buildPromotionRows, GRANTED} from "@components/builds/promotions/buildPromotionRows";

const query = `
    query BuildPromotions($buildId: Int!) {
        build(id: $buildId) {
            id
            authorizations {
                name
                action
                authorized
            }
            branch {
                # The promote dialog loads the levels, and their fields, of this branch
                id
                promotionLevels {
                    id
                    name
                    image
                    description
                    annotatedDescription
                }
            }
            promotionRuns {
                id
                creation {
                    time
                    user
                    ${gqlSignatureActorFields}
                }
                authorizations {
                    name
                    action
                    authorized
                }
                description
                annotatedDescription
                promotionLevel {
                    id
                    name
                    fields {
                        name
                        displayName
                        type
                    }
                }
                fieldValues {
                    name
                    value
                }
            }
        }
    }
`

/**
 * Alias of the conditions of a level in `conditionsQuery`.
 */
const conditionsAlias = promotionLevelId => `pl${promotionLevelId}`

/**
 * The auto promotion conditions of the levels the build does not have, with their state for the build,
 * in one request: the state of each row, and its short fact. `Build.notGrantedPromotions` is not
 * used, being empty when the branch does not show the medals of the levels not granted, while the
 * build page always shows every level.
 */
const conditionsQuery = promotionLevelIds => `
    query BuildPromotionsConditions($buildId: Int!) {
        build(id: $buildId) {
            ${promotionLevelIds.map(id => `
            ${conditionsAlias(id)}: autoPromotionConditions(promotionLevelId: ${Number(id)}) {
                state
                validationStamps {
                    passed
                    failed
                    expectation
                    lastRun {
                        id
                    }
                }
                promotionLevels {
                    promotionRun {
                        id
                    }
                }
            }`).join('')}
        }
    }
`

/**
 * The Promotions section of the build page (#2307): one compact row per promotion level of the
 * branch, in the branch's order, granted or not. No level is ever hidden, collapsed or summarised,
 * and the section itself cannot be collapsed.
 */
/**
 * What makes the rows stale: a validation can change the state of a level, or promote the build,
 * from another section of the page.
 */
const refreshEvents = [BUILD_VALIDATED, BUILD_PROMOTED]

export default function BuildContentPromotions({build}) {

    const [reloadCount, setReloadCount] = useState(0)

    const reload = () => {
        setReloadCount(prev => prev + 1)
    }

    const eventsCount = useEventsForRefresh(refreshEvents)

    const {data, loading, finished} = useQuery(query, {
        variables: {buildId: Number(build.id)},
        deps: [build.id, reloadCount, eventsCount],
    })

    const buildData = data?.build
    const promotionLevels = buildData?.branch?.promotionLevels ?? []
    const promotionRuns = buildData?.promotionRuns ?? []

    const grantedIds = new Set(promotionRuns.map(run => String(run.promotionLevel.id)))
    const notGrantedIds = promotionLevels
        .map(promotionLevel => String(promotionLevel.id))
        .filter(id => !grantedIds.has(id))

    // Asked again each time the levels and runs have been loaded
    const {
        data: conditionsData,
        loading: conditionsLoading,
        finished: conditionsFinished,
        error: conditionsError,
    } = useQuery(
        conditionsQuery(notGrantedIds),
        {
            variables: {buildId: Number(build.id)},
            condition: !!buildData && notGrantedIds.length > 0,
            deps: [buildData],
        }
    )

    const conditions = {}
    if (conditionsData?.build) {
        notGrantedIds.forEach(id => {
            const levelConditions = conditionsData.build[conditionsAlias(id)]
            // `undefined` for a level loaded since, still unknown
            if (levelConditions !== undefined) {
                conditions[id] = levelConditions
            }
        })
    }

    // Conditions which could not be loaded: the levels read as not granted rather than waiting forever
    if (conditionsError) {
        notGrantedIds.forEach(id => {
            if (conditions[id] === undefined) {
                conditions[id] = null
            }
        })
    }

    const rows = buildPromotionRows({promotionLevels, promotionRuns, conditions})
    const grantedCount = rows.filter(row => row.status === GRANTED).length

    const firstLoading = !buildData && (loading || !finished)
    const conditionsPending = notGrantedIds.length > 0 && !conditionsData && !conditionsError && (conditionsLoading || !conditionsFinished)

    return (
        <BuildSection
            id="promotions"
            title="Promotions"
            count={buildData ? `${grantedCount} / ${rows.length} granted` : undefined}
            collapsible={false}
            loading={firstLoading || conditionsPending}
        >
            {
                rows.length > 0 ?
                    <ol className="ot-build-promotions" data-testid="build-promotions">
                        {
                            rows.map(row =>
                                <BuildPromotionRow
                                    key={row.promotionLevel.id}
                                    build={buildData}
                                    row={row}
                                    onChange={reload}
                                />
                            )
                        }
                    </ol> :
                    <span className="ot-build-promotions-empty" data-testid="build-promotions-empty">
                        The branch has no promotion level.
                    </span>
            }
        </BuildSection>
    )
}
