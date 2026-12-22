import {
    changesSinceEntries,
    changesSinceQuery,
    distanceText,
    NONE_BEFORE,
    resolvedEntries,
    SINCE_DISABLED_REASON,
} from "@components/branches/changelog/changesSinceModel"

const STANDARD = 'net.nemerosa.ontrack.service.StandardBuildFilterProvider'

describe('changesSinceEntries', () => {

    it('starts with the previous build, as an empty filter', () => {
        const [previous] = changesSinceEntries()
        expect(previous).toEqual({key: 'previous', group: 'previous', label: 'Previous build', filter: {}})
    })

    it('has one entry per promotion level, in the given order', () => {
        const entries = changesSinceEntries({
            promotionLevels: [{id: 2, name: 'GOLD'}, {id: 1, name: 'BRONZE'}],
        })
        expect(entries.map(it => it.label)).toEqual(['Previous build', 'Last GOLD', 'Last BRONZE'])
        expect(entries[1].filter).toEqual({withPromotionLevel: 'GOLD'})
        expect(entries[1].promotionLevel).toEqual({id: 2, name: 'GOLD'})
    })

    it('offers the saved standard filters with their single-build criteria only', () => {
        const entries = changesSinceEntries({
            buildFilterResources: [
                {type: STANDARD, name: 'Releases', data: {count: 10, withDisplayName: '^\\d+\\.\\d+\\.\\d+$', name: 'Releases'}},
            ],
        })
        expect(entries[1]).toEqual({
            key: 'filter-0',
            group: 'filter',
            label: 'Releases',
            filter: {withDisplayName: '^\\d+\\.\\d+\\.\\d+$'},
        })
    })

    it('disables a filter using since criteria, or in error', () => {
        const entries = changesSinceEntries({
            buildFilterResources: [
                {type: STANDARD, name: 'Since GOLD', data: {sincePromotionLevel: 'GOLD'}},
                {type: STANDARD, name: 'Broken', error: 'Promotion level not found', data: {}},
            ],
        })
        expect(entries[1]).toEqual({key: 'filter-0', group: 'filter', label: 'Since GOLD', disabledReason: SINCE_DISABLED_REASON})
        expect(entries[2].disabledReason).toBe('Promotion level not found')
        expect(entries[2].filter).toBeUndefined()
    })

    it('keeps two filters with the same name apart', () => {
        const entries = changesSinceEntries({
            buildFilterResources: [
                {type: STANDARD, name: 'Releases', data: {withDisplayName: '^1'}},
                {type: STANDARD, name: 'Releases', data: {withDisplayName: '^2'}},
            ],
        })
        expect(entries[1].key).not.toBe(entries[2].key)
        expect(Object.keys(changesSinceQuery(entries).aliases)).toHaveLength(3)
    })

    it('leaves out the filters which are not standard ones', () => {
        const entries = changesSinceEntries({
            buildFilterResources: [{type: 'other', name: 'Other', data: {}}],
        })
        expect(entries).toHaveLength(1)
    })
})

describe('changesSinceQuery', () => {

    it('has one aliased field per entry with a filter', () => {
        const entries = changesSinceEntries({
            promotionLevels: [{id: 1, name: 'GOLD'}],
            buildFilterResources: [{type: STANDARD, name: 'Since', data: {sincePromotionLevel: 'GOLD'}}],
        })
        const {query, variables, aliases} = changesSinceQuery(entries)
        expect(aliases).toEqual({'previous': 'e0', 'promotion-1': 'e1'})
        expect(variables).toEqual({f0: {}, f1: {withPromotionLevel: 'GOLD'}})
        expect(query).toContain('$id: Int!, $f0: StandardBuildFilter!, $f1: StandardBuildFilter!')
        expect(query).toContain('e0: lastBuildBefore(filter: $f0)')
        expect(query).toContain('e1: lastBuildBefore(filter: $f1)')
        expect(query).not.toContain('$f2')
    })
})

describe('resolvedEntries', () => {

    const entries = changesSinceEntries({
        promotionLevels: [{id: 1, name: 'GOLD'}, {id: 2, name: 'SILVER'}, {id: 3, name: 'BRONZE'}],
    })
    const {aliases} = changesSinceQuery(entries)

    it('gives each entry its build and distance, or why it has none', () => {
        const build = {id: 10, name: '10'}
        const resolved = resolvedEntries(entries, aliases, {
            e0: {build, distance: 1, error: null},
            e1: {build: null, distance: null, error: null},
            e2: {build: null, distance: null, error: 'Not valid'},
        })
        expect(resolved[0].build).toBe(build)
        expect(resolved[0].distance).toBe(1)
        expect(resolved[1].disabledReason).toBe(NONE_BEFORE)
        expect(resolved[2].disabledReason).toBe('Not valid')
        // Not returned (yet)
        expect(resolved[3].build).toBeUndefined()
        expect(resolved[3].disabledReason).toBeUndefined()
    })
})

describe('distanceText', () => {
    it('counts the builds back', () => {
        expect(distanceText(1)).toBe('1 build back')
        expect(distanceText(3)).toBe('3 builds back')
        expect(distanceText(null)).toBe('')
    })
})
