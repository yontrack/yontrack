import {useQuery} from "@components/services/GraphQL";
import LoadingInline from "@components/common/LoadingInline";
import {gql} from "graphql-request";
import {Badge} from "antd";
import NotificationBadgeCluster, {mostSevereNotificationBucket} from "@components/primitives/NotificationBadgeCluster";
import {bucketNotificationTypes} from "@components/extension/notifications/notificationBuckets";

const noCounts = {success: 0, running: 0, error: 0}

/**
 * Fetches an entity's notification records and hands the counts to the badges.
 *
 * This component owns the QUERY only. How the counts look is
 * `NotificationBadgeCluster`'s job, and how one count looks is `StatePill`'s, so
 * the badges read identically wherever they are used.
 *
 * Two presentations, picked by whether `children` is given:
 *   - with children, a single antd `Badge` corner count decorating them - this
 *     is the promotion medal in the builds table, where three pills would not fit;
 *   - without, the full cluster - one pill per bucket.
 *
 * They COUNT NOTIFICATION RECORDS, not workflows; see
 * `docs/adr/0002-promotion-run-badges-count-notifications.md`.
 *
 * `counts`, when given, are the counts already loaded by `useEntityNotificationCounts`: nothing is
 * queried, and nothing is shown loading. The promotion medal of the builds table loads them once
 * for its corner count and for its popover, which opens with them (#2190).
 */
export default function EntityNotificationsBadge({entityType, entityId, href, showText = false, counts: givenCounts, children}) {

    // Counts already loaded by the caller are not queried again
    const {counts: queriedCounts, loaded} = useEntityNotificationCounts(entityType, entityId, {
        condition: givenCounts === undefined,
    })
    const counts = givenCounts ?? queriedCounts

    // On a 22px medal there is only room for one number, so the corner count
    // shows the most severe non-empty bucket. Which bucket that is, and what
    // colour it takes, is decided in `NotificationBadgeCluster` alongside the
    // buckets themselves - the two presentations must not disagree.
    const worst = mostSevereNotificationBucket(counts)

    return (
        <>
            {
                children &&
                <Badge
                    overflowCount={10}
                    showZero={false}
                    count={worst?.count ?? 0}
                    title=""
                    color={worst?.badgeColour}
                    size="small"
                >
                    {children}
                </Badge>
            }
            {
                !children &&
                <LoadingInline
                    loading={givenCounts === undefined && !loaded}
                    text=""
                >
                    <NotificationBadgeCluster
                        counts={counts}
                        href={href}
                        showText={showText}
                    />
                </LoadingInline>
            }
        </>
    )
}

/**
 * Loads the counts of an entity's notification records, per bucket, for `EntityNotificationsBadge`.
 *
 * @param entityType Type of the entity
 * @param entityId ID of the entity
 * @param condition Whether to load them
 * @return `counts` (no notification until loaded) and whether they are `loaded`
 */
export function useEntityNotificationCounts(entityType, entityId, {condition = true} = {}) {
    const {data, loading, finished} = useQuery(
        gql`
            query EntityNotificationsStatuses(
                $entityType: ProjectEntityType!,
                $entityId: Int!,
            ) {
                notificationRecords(
                    eventEntityType: $entityType,
                    eventEntityId: $entityId,
                    sourceId: "entity-subscription",
                ) {
                    pageItems {
                        result {
                            type
                        }
                    }
                }
            }
        `,
        {
            variables: {entityType, entityId: Number(entityId)},
            deps: [entityType, entityId],
            condition,
            initialData: noCounts,
            dataFn: data => bucketNotificationTypes(
                data.notificationRecords?.pageItems?.map(record => record.result.type) ?? []
            ),
        }
    )
    return {counts: data ?? noCounts, loaded: finished && !loading}
}
