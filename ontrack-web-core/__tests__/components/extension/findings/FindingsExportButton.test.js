import "@testing-library/jest-dom"
import {fireEvent, render, screen} from "@testing-library/react"
import {FindingsExportMenu, findingsExportText} from "@components/extension/findings/FindingsExportButton"
import {buildFindingsExportUri, projectFindingsExportUri} from "@components/common/Links"

Object.defineProperty(window, 'matchMedia', {
    writable: true,
    value: jest.fn().mockImplementation(query => ({
        matches: false,
        media: query,
        onchange: null,
        addListener: jest.fn(),
        removeListener: jest.fn(),
        addEventListener: jest.fn(),
        removeEventListener: jest.fn(),
        dispatchEvent: jest.fn(),
    })),
})

describe('the export of the findings of a page', () => {

    it('says how many findings it exports', () => {
        expect(findingsExportText(0)).toBe('Export 0 findings')
        expect(findingsExportText(1)).toBe('Export 1 finding')
        expect(findingsExportText(123)).toBe('Export 123 findings')
    })

    it('offers SARIF, HTML and CSV, each a download link', async () => {
        render(<FindingsExportMenu count={3} maxRows={5000} uriOf={format => `/export?format=${format}`}/>)
        expect(screen.getByTestId('findings-export')).toHaveTextContent('Export 3 findings')
        expect(screen.queryByTestId('findings-export-truncated')).toBeNull()
        fireEvent.click(screen.getByTestId('findings-export'))
        for (const format of ['sarif', 'html', 'csv']) {
            const link = await screen.findByTestId(`findings-export-${format}`)
            expect(link).toHaveAttribute('href', `/export?format=${format}`)
            expect(link).toHaveAttribute('download')
        }
        expect(screen.getByTestId('findings-export-sarif')).toHaveTextContent('SARIF')
        expect(screen.getByTestId('findings-export-html')).toHaveTextContent('HTML report')
        expect(screen.getByTestId('findings-export-csv')).toHaveTextContent('CSV')
    })

    it('warns when there are more findings than an export holds', () => {
        render(<FindingsExportMenu count={6000} maxRows={5000} uriOf={() => '/export'}/>)
        expect(screen.getByTestId('findings-export-truncated')).toBeInTheDocument()
    })

    it('cannot export nothing', () => {
        render(<FindingsExportMenu count={0} maxRows={5000} uriOf={() => '/export'}/>)
        expect(screen.getByTestId('findings-export')).toBeDisabled()
    })
})

describe('the download URIs of the exports', () => {

    it('carry the format, the filter and the sort of the project page', () => {
        expect(projectFindingsExportUri({id: 12}, 'sarif', {severity: 'HIGH', branch: 'release/1.0', scanner: ''}, 'EXPOSED_FOR'))
            .toBe('/api/protected/downloads/findings/project/12/export?format=sarif&severity=HIGH&branch=release%2F1.0&sort=EXPOSED_FOR')
        expect(projectFindingsExportUri({id: 12}, 'csv', {}, 'DEFAULT'))
            .toBe('/api/protected/downloads/findings/project/12/export?format=csv')
    })

    it('carry the format and the filter of the build page', () => {
        expect(buildFindingsExportUri({id: 42}, 'html', {validationStamp: 'image-scan', newOnly: true}))
            .toBe('/api/protected/downloads/findings/builds/42/export?format=html&validationStamp=image-scan&newOnly=true')
    })
})
