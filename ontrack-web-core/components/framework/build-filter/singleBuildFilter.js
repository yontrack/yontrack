import dayjs from "dayjs";

/**
 * The criteria of a standard build filter which test a single build: what the Finding page reads
 * its boundaries against, and what the branch page's "Changes since" resolves a reference build
 * with.
 */

/** Type of the standard build filters. */
export const STANDARD_BUILD_FILTER_TYPE = 'net.nemerosa.ontrack.service.StandardBuildFilterProvider'

/** The criteria whose result moves with the head of the branch, not with a given build. */
export const SINCE_CRITERIA = [
    'sincePromotionLevel',
    'sinceValidationStamp',
    'sinceValidationStampStatus',
    'sinceProperty',
    'sincePropertyValue',
]

const DATE_CRITERIA = ['afterDate', 'beforeDate']

/** The criteria testing a single build. */
export const SINGLE_BUILD_CRITERIA = [
    'withPromotionLevel',
    'withValidationStamp',
    'withValidationStampStatus',
    'withProperty',
    'withPropertyValue',
    'linkedFrom',
    'linkedFromPromotion',
    'linkedTo',
    'linkedToPromotion',
    'withDisplayName',
    ...DATE_CRITERIA,
    'assisted',
    'actor',
]

/** Whether the data of a filter uses a `since*` criterion. */
export const usesSinceCriterion = (data) => SINCE_CRITERIA.some(field => !!data?.[field])

/**
 * The single-build criteria of the data of a build filter, always in the same order: no `count`, no
 * `since*`, no name, nothing empty, and the dates as days.
 */
export function singleBuildCriteria(data) {
    const criteria = {}
    SINGLE_BUILD_CRITERIA.forEach(field => {
        const value = data?.[field]
        if (value !== undefined && value !== null && value !== '') {
            criteria[field] = DATE_CRITERIA.includes(field) ? dayjs(value).format('YYYY-MM-DD') : value
        }
    })
    return criteria
}
