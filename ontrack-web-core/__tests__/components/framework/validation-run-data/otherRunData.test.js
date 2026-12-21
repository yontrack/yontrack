import "@testing-library/jest-dom"
import {render, screen, within} from "@testing-library/react"
import MetricsValidationDataType
    from "@components/framework/validation-run-data/general.validation.MetricsValidationDataType"
import TextValidationDataType from "@components/framework/validation-run-data/general.validation.TextValidationDataType"
import AutoVersioningValidationDataType
    from "@components/framework/validation-run-data/av.validation.AutoVersioningValidationDataType"
import OnPromotionValidationDataType
    from "@components/framework/validation-run-data/general.validation.OnPromotionValidationDataType"

/**
 * The run data of metrics, texts, auto-versioning and promotions (#2279)
 */

const metrics = {p95: 381.9, errors: 0.0021, heap: 612, p50: 112.4, rps: 1840.2, p99: 912}

describe('MetricsValidationDataType', () => {

    it('shows the first three metrics by name inline, and how many more', () => {
        render(<MetricsValidationDataType metrics={metrics}/>)
        expect(screen.getByTestId('run-data-metrics')).toHaveTextContent('errors 0.0021 · heap 612 · p50 112.4')
        expect(screen.getByText('+3 more')).toBeInTheDocument()
    })

    it('shows them all in a table on the card, sorted by name', () => {
        render(<MetricsValidationDataType size="card" metrics={metrics}/>)
        expect(screen.getByText('Metrics · 6')).toBeInTheDocument()
        const rows = within(screen.getByRole('table')).getAllByRole('row')
        expect(rows.map(it => it.textContent)).toEqual([
            'errors0.0021', 'heap612', 'p50112.4', 'p95381.9', 'p99912', 'rps1,840.2',
        ])
        expect(screen.queryByText(/more$/)).not.toBeInTheDocument()
    })

    it('caps the card at 8 rows', () => {
        const many = Object.fromEntries(Array.from({length: 11}, (_, i) => [`m${String(i).padStart(2, '0')}`, i]))
        render(<MetricsValidationDataType size="card" metrics={many}/>)
        expect(within(screen.getByRole('table')).getAllByRole('row')).toHaveLength(8)
        expect(screen.getByText('+3 more')).toBeInTheDocument()
    })
})

describe('TextValidationDataType', () => {

    const text = 'Smoke tests on staging-eu:\n3 endpoints slower than baseline'

    it('keeps the text on one line inline', () => {
        render(<TextValidationDataType value={text}/>)
        expect(screen.getByTestId('run-data-text')).toHaveStyle({whiteSpace: 'nowrap', textOverflow: 'ellipsis'})
    })

    it('keeps its line breaks on the card', () => {
        render(<TextValidationDataType size="card" value={text}/>)
        expect(screen.getByTestId('run-data-text')).toHaveStyle({whiteSpace: 'pre-wrap'})
        expect(screen.getByTestId('run-data-text').textContent).toBe(text)
    })
})

describe('AutoVersioningValidationDataType', () => {

    it('says a dependency is behind its latest version', () => {
        render(<AutoVersioningValidationDataType project="acme-api" version="4.2.1" latestVersion="4.3.0" path="gradle.properties" time={1200}/>)
        expect(screen.getByText('acme-api')).toBeInTheDocument()
        expect(screen.getByText('4.2.1')).toBeInTheDocument()
        expect(screen.getByText('4.3.0')).toBeInTheDocument()
        expect(screen.getByText('Behind')).toBeInTheDocument()
    })

    it('says a dependency is up to date, without repeating the version', () => {
        render(<AutoVersioningValidationDataType project="acme-ui" version="2.0.4" latestVersion="2.0.4" path="package.json" time={1200}/>)
        expect(screen.getAllByText('2.0.4')).toHaveLength(1)
        expect(screen.getByText('Up to date')).toBeInTheDocument()
    })

    it('shows the path and the time of the check on the card', () => {
        render(<AutoVersioningValidationDataType size="card" project="acme-api" version="4.2.1" latestVersion="4.3.0" path="gradle.properties" time={1200}/>)
        expect(screen.getByText('Dependency version')).toBeInTheDocument()
        expect(screen.getByText('gradle.properties')).toBeInTheDocument()
        expect(screen.getByText('checked in 1.2 s')).toBeInTheDocument()
    })
})

describe('OnPromotionValidationDataType', () => {

    const data = {buildId: 12, project: 'acme-api', branch: 'release-4.3', build: '4.3.0', promotion: 'GOLD', promotionRunId: 34}

    it('links the build and its promotion inline', () => {
        render(<OnPromotionValidationDataType {...data}/>)
        expect(screen.getByRole('link', {name: /acme-api 4.3.0/})).toHaveAttribute('href', '/build/12')
        expect(screen.getByRole('link', {name: /GOLD/})).toHaveAttribute('href', '/promotionRun/34')
    })

    it('draws the linked build as a block on the card', () => {
        render(<OnPromotionValidationDataType size="card" {...data}/>)
        expect(screen.getByText('Promoted dependency')).toBeInTheDocument()
        expect(screen.getByText('acme-api · release-4.3')).toBeInTheDocument()
        expect(screen.getByText('Validated when 4.3.0 was promoted to GOLD')).toBeInTheDocument()
    })
})

describe('AutoVersioningValidationDataType card wording', () => {

    it('says which version is used and which one is the latest', () => {
        render(<AutoVersioningValidationDataType size="card" project="acme-api" version="4.2.1" latestVersion="4.3.0" path="gradle.properties" time={1200}/>)
        expect(screen.getByText('uses')).toBeInTheDocument()
        expect(screen.getByText('latest')).toBeInTheDocument()
    })
})
