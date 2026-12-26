import {
    buildFindingsFilterFromQuery,
    buildFindingsFilterToQuery,
    buildFindingsScanners,
    buildFindingsStamps,
    findingsBuildName,
    hasFindingsSection,
} from "@components/extension/findings/build/buildFindingsModel"
import {buildFindingsUri} from "@components/common/Links"

describe('buildFindingsFilterFromQuery', () => {

    it('is empty without a query', () => {
        expect(buildFindingsFilterFromQuery()).toEqual({})
        expect(buildFindingsFilterFromQuery({id: '12'})).toEqual({})
    })

    it('reads every criterion', () => {
        expect(buildFindingsFilterFromQuery({
            id: '12',
            severity: 'HIGH',
            kind: 'IMAGE',
            scanner: 'trivy',
            validationStamp: 'SECURITY.IMAGE',
            newOnly: 'true',
        })).toEqual({
            severity: 'HIGH',
            kind: 'IMAGE',
            scanner: 'trivy',
            validationStamp: 'SECURITY.IMAGE',
            newOnly: true,
        })
    })

    it('leaves out the values outside of their enumeration, and the blank ones', () => {
        expect(buildFindingsFilterFromQuery({severity: 'SEVERE', kind: 'NOPE', scanner: '  '})).toEqual({})
    })

    it('applies newOnly only when it reads true', () => {
        expect(buildFindingsFilterFromQuery({newOnly: 'false'})).toEqual({})
        expect(buildFindingsFilterFromQuery({newOnly: 'yes'})).toEqual({})
        expect(buildFindingsFilterFromQuery({newOnly: ['true', 'false']})).toEqual({newOnly: true})
    })
})

describe('buildFindingsFilterToQuery', () => {

    it('keeps only the criteria which apply', () => {
        expect(buildFindingsFilterToQuery({severity: 'LOW', kind: undefined, scanner: '', validationStamp: null, newOnly: false}))
            .toEqual({severity: 'LOW'})
    })

    it('writes newOnly as true', () => {
        expect(buildFindingsFilterToQuery({newOnly: true})).toEqual({newOnly: 'true'})
    })

    it('reads back what it writes', () => {
        const filter = {severity: 'CRITICAL', kind: 'DEPENDENCIES', scanner: 'grype', validationStamp: 'DEPS', newOnly: true}
        expect(buildFindingsFilterFromQuery(buildFindingsFilterToQuery(filter))).toEqual(filter)
    })
})

describe('buildFindingsUri', () => {

    it('is the page of the build without a filter', () => {
        expect(buildFindingsUri({id: 7})).toBe('/extension/findings/build/7')
    })

    it('carries the filter in the query', () => {
        expect(buildFindingsUri({id: 7}, {newOnly: true})).toBe('/extension/findings/build/7?newOnly=true')
        expect(buildFindingsUri({id: 7}, {severity: 'HIGH', validationStamp: 'SECURITY IMAGE'}))
            .toBe('/extension/findings/build/7?severity=HIGH&validationStamp=SECURITY+IMAGE')
    })
})

describe('options of the filter', () => {

    it('sorts the scanners and keeps the one of the filter', () => {
        expect(buildFindingsScanners(['trivy', 'grype'])).toEqual(['grype', 'trivy'])
        expect(buildFindingsScanners(null, 'zap')).toEqual(['zap'])
        expect(buildFindingsScanners(['trivy'], 'trivy')).toEqual(['trivy'])
    })

    it('takes the stamps from the scans, once each', () => {
        const scans = [
            {id: 1, validationStamp: {id: 10, name: 'SECURITY.IMAGE'}},
            {id: 2, validationStamp: {id: 11, name: 'SECURITY.DEPS'}},
        ]
        expect(buildFindingsStamps(scans)).toEqual(['SECURITY.DEPS', 'SECURITY.IMAGE'])
        expect(buildFindingsStamps([], 'OLD')).toEqual(['OLD'])
    })
})

describe('build page', () => {

    it('shows the Findings section only for a build having a summary', () => {
        expect(hasFindingsSection({findingsSummary: {count: 0}})).toBe(true)
        expect(hasFindingsSection({findingsSummary: null})).toBe(false)
        expect(hasFindingsSection(undefined)).toBe(false)
    })

    it('names a build by its display name first', () => {
        expect(findingsBuildName({name: '41', displayName: '1.2.0'})).toBe('1.2.0')
        expect(findingsBuildName({name: '41'})).toBe('41')
    })
})
