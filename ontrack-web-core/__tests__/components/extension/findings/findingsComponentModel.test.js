import {
    componentSelectValue,
    exposureComponent,
    exposureTimeline,
    findingComponentOptions,
    findingsFilterFromQuery,
    findingsFilterToQuery,
    NO_COMPONENT,
    sortedComponents,
    updateFindingsFilter,
} from "@components/extension/findings/findingsModel"
import {
    buildFindingsFilterFromQuery,
    buildFindingsFilterToQuery,
} from "@components/extension/findings/build/buildFindingsModel"
import {
    buildFindingsExportUri,
    projectFindingsExportUri,
    projectFindingsUri,
} from "@components/common/Links"

// #2302 - the component of the scans, as a criterion of the filters of the findings

describe('the component in the filter of the findings of a project', () => {

    it('is read from the query of the URL', () => {
        expect(findingsFilterFromQuery({component: 'frontend'})).toEqual({component: 'frontend'})
        expect(findingsFilterFromQuery({noComponent: 'true'})).toEqual({noComponent: true})
    })

    it('applies noComponent only when it reads true', () => {
        expect(findingsFilterFromQuery({noComponent: 'false'})).toEqual({})
        expect(findingsFilterFromQuery({component: ' '})).toEqual({})
    })

    it('trims the component, so that a URL carrying the "No component" value is a plain component', () => {
        expect(findingsFilterFromQuery({component: '  frontend '})).toEqual({component: 'frontend'})
        const filter = findingsFilterFromQuery({component: NO_COMPONENT})
        expect(filter).toEqual({component: 'none'})
        expect(componentSelectValue(filter)).toBe('none')
        expect(buildFindingsFilterFromQuery({component: NO_COMPONENT})).toEqual({component: 'none'})
    })

    it('never sends a component together with noComponent', () => {
        expect(findingsFilterFromQuery({component: 'frontend', noComponent: 'true'})).toEqual({noComponent: true})
    })

    it('is written in the query of the URL, and read back', () => {
        expect(findingsFilterToQuery({component: 'frontend'})).toEqual({component: 'frontend'})
        expect(findingsFilterToQuery({noComponent: true})).toEqual({noComponent: 'true'})
        expect(findingsFilterToQuery({noComponent: false})).toEqual({})
        const url = new URL(projectFindingsUri({id: 1}, {severity: 'HIGH', component: 'backend'}), 'http://localhost')
        expect(url.search).toBe('?severity=HIGH&component=backend')
        expect(findingsFilterFromQuery(Object.fromEntries(url.searchParams))).toEqual({severity: 'HIGH', component: 'backend'})
    })

    it('is carried by the export of the findings of a project', () => {
        expect(projectFindingsExportUri({id: 3}, 'CSV', {component: 'frontend'}))
            .toBe('/api/protected/downloads/findings/project/3/export?format=CSV&component=frontend')
        expect(projectFindingsExportUri({id: 3}, 'CSV', {noComponent: true}))
            .toBe('/api/protected/downloads/findings/project/3/export?format=CSV&noComponent=true')
    })
})

describe('the component in the filter of the findings of a build', () => {

    it('is read from the query of the URL, exclusive of noComponent', () => {
        expect(buildFindingsFilterFromQuery({component: 'frontend', newOnly: 'true'})).toEqual({component: 'frontend', newOnly: true})
        expect(buildFindingsFilterFromQuery({noComponent: 'true'})).toEqual({noComponent: true})
        expect(buildFindingsFilterFromQuery({noComponent: 'yes'})).toEqual({})
        expect(buildFindingsFilterFromQuery({component: 'frontend', noComponent: 'true'})).toEqual({noComponent: true})
    })

    it('reads back what it writes', () => {
        const filter = {severity: 'HIGH', component: 'backend'}
        expect(buildFindingsFilterFromQuery(buildFindingsFilterToQuery(filter))).toEqual(filter)
        expect(buildFindingsFilterToQuery({noComponent: true})).toEqual({noComponent: 'true'})
    })

    it('is carried by the export of the findings of a build', () => {
        expect(buildFindingsExportUri({id: 7}, 'SARIF', {noComponent: true}))
            .toBe('/api/protected/downloads/findings/builds/7/export?format=SARIF&noComponent=true')
    })
})

describe('the Component select', () => {

    it('sets a component, no component, or none', () => {
        expect(updateFindingsFilter({severity: 'LOW', noComponent: true}, 'component', 'frontend'))
            .toEqual({severity: 'LOW', component: 'frontend'})
        expect(updateFindingsFilter({severity: 'LOW', component: 'frontend'}, 'component', NO_COMPONENT))
            .toEqual({severity: 'LOW', noComponent: true})
        expect(updateFindingsFilter({severity: 'LOW', component: 'frontend'}, 'component', undefined))
            .toEqual({severity: 'LOW'})
    })

    it('changes any other criterion as it is', () => {
        expect(updateFindingsFilter({component: 'frontend'}, 'severity', 'HIGH'))
            .toEqual({component: 'frontend', severity: 'HIGH'})
    })

    it('shows the criterion of the filter', () => {
        expect(componentSelectValue({})).toBeUndefined()
        expect(componentSelectValue({component: 'frontend'})).toBe('frontend')
        expect(componentSelectValue({noComponent: true})).toBe(NO_COMPONENT)
    })

    it('lists the components of the project, sorted, then No component', () => {
        expect(findingComponentOptions(['frontend', 'backend'], {})).toEqual([
            {value: 'backend', label: 'backend'},
            {value: 'frontend', label: 'frontend'},
            {value: NO_COMPONENT, label: 'No component'},
        ])
    })

    it('has no option, and is hidden, for a project without any tagged scan', () => {
        expect(findingComponentOptions([], {})).toEqual([])
        expect(findingComponentOptions(undefined, {})).toEqual([])
    })

    it('keeps the component of the filter, even when the project does not list it', () => {
        expect(findingComponentOptions([], {component: 'gone'}).map(it => it.value)).toEqual(['gone', NO_COMPONENT])
        expect(findingComponentOptions([], {noComponent: true}).map(it => it.value)).toEqual([NO_COMPONENT])
    })
})

describe('the components of a finding', () => {

    it('are sorted', () => {
        expect(sortedComponents(['frontend', 'backend'])).toEqual(['backend', 'frontend'])
        expect(sortedComponents(undefined)).toEqual([])
    })

    it('of an exposure, is the one of its latest scan', () => {
        expect(exposureComponent({latestComponent: 'frontend'})).toBe('frontend')
        expect(exposureComponent({latestComponent: null})).toBeNull()
        expect(exposureComponent({})).toBeNull()
    })

    it('is given to each lane of the exposure timeline', () => {
        const exposure = (branchId, stampId, latestComponent) => ({
            branch: {id: branchId, name: `b${branchId}`},
            validationStamp: {id: stampId, name: `s${stampId}`},
            latestComponent,
            periods: [{startedAt: '2026-12-01T00:00:00Z', endedAt: null}],
        })
        const timeline = exposureTimeline(
            [exposure(1, 1, 'frontend'), exposure(1, 2, null)],
            new Date('2026-12-10T00:00:00Z'),
        )
        expect(timeline.lanes.map(lane => lane.component)).toEqual(['frontend', null])
    })
})
