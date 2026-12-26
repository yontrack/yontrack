import "@testing-library/jest-dom"
import {render, screen} from "@testing-library/react"
import FindingsValidationDataType
    from "@components/framework/validation-run-data/findings.validation.FindingsValidationDataType"
import CHMLValidationDataType from "@components/framework/validation-run-data/general.validation.CHMLValidationDataType"

const config = {
    warningLevel: {level: 'HIGH', value: 5},
    failedLevel: {level: 'CRITICAL', value: 1},
}

describe('FindingsValidationDataType run data, inline', () => {

    it('shows the counts per severity as severity tags, short, their label spelled out', () => {
        render(<FindingsValidationDataType
            levels={{CRITICAL: 1, HIGH: 2, MEDIUM: 3, LOW: 4}}
            unknown={0}
            accepted={0}
        />)
        expect(screen.getByText('C 1')).toHaveAttribute('aria-label', '1 critical finding')
        expect(screen.getByText('H 2')).toHaveAttribute('aria-label', '2 high findings')
        expect(screen.getByText('M 3')).toBeInTheDocument()
        expect(screen.getByText('L 4')).toBeInTheDocument()
    })

    it('keeps a severity with no finding, muted', () => {
        render(<FindingsValidationDataType
            levels={{CRITICAL: 0, HIGH: 1, MEDIUM: 0, LOW: 0}}
            unknown={0}
            accepted={0}
        />)
        expect(screen.getByText('C 0')).toBeInTheDocument()
        expect(screen.getByText('L 0')).toBeInTheDocument()
    })

    it('shows the unknown and accepted counts when there are some', () => {
        render(<FindingsValidationDataType
            levels={{CRITICAL: 1, HIGH: 0, MEDIUM: 0, LOW: 0}}
            unknown={5}
            accepted={6}
        />)
        expect(screen.getByText('U 5')).toBeInTheDocument()
        expect(screen.getByText('· 6 accepted')).toBeInTheDocument()
    })

    it('hides the unknown and accepted counts when there are none', () => {
        render(<FindingsValidationDataType
            levels={{CRITICAL: 7, HIGH: 7, MEDIUM: 7, LOW: 7}}
            unknown={0}
            accepted={0}
        />)
        expect(screen.getAllByText(/^[CHML] 7$/)).toHaveLength(4)
        expect(screen.queryByText(/^U /)).not.toBeInTheDocument()
        expect(screen.queryByText(/accepted/)).not.toBeInTheDocument()
    })

    it('says so when the scan found nothing', () => {
        render(<FindingsValidationDataType levels={{CRITICAL: 0, HIGH: 0, MEDIUM: 0, LOW: 0}}/>)
        expect(screen.getByText('No findings')).toBeInTheDocument()
        expect(screen.queryByText('C 0')).not.toBeInTheDocument()
    })
})

describe('FindingsValidationDataType run data, card', () => {

    it('titles the card with the kind of scan and the number of findings, accepted ones included', () => {
        render(<FindingsValidationDataType
            size="card"
            levels={{CRITICAL: 2, HIGH: 7, MEDIUM: 18, LOW: 15}}
            unknown={1}
            accepted={3}
            kind="IMAGE"
        />)
        expect(screen.getByText('Image scan · 46 findings')).toBeInTheDocument()
    })

    it('names the component of the scan in the title, when tagged', () => {
        render(<FindingsValidationDataType
            size="card"
            levels={{CRITICAL: 1, HIGH: 1, MEDIUM: 0, LOW: 0}}
            kind="IMAGE"
            component="frontend"
        />)
        expect(screen.getByText('Image scan · frontend · 2 findings')).toBeInTheDocument()
    })

    it('titles a scan of unknown kind as a security scan', () => {
        render(<FindingsValidationDataType size="card" levels={{CRITICAL: 1, HIGH: 0, MEDIUM: 0, LOW: 0}}/>)
        expect(screen.getByText('Security scan · 1 finding')).toBeInTheDocument()
    })

    it('shows a tile per severity, named in full', () => {
        render(<FindingsValidationDataType size="card" levels={{CRITICAL: 2, HIGH: 0, MEDIUM: 18, LOW: 15}}/>)
        expect(screen.getByTestId('run-data-severity-CRITICAL')).toHaveTextContent('Critical2')
        expect(screen.getByTestId('run-data-severity-HIGH')).toHaveTextContent('High0')
    })

    it('outlines the tile which crossed the failure threshold, and spells out the thresholds', () => {
        render(<FindingsValidationDataType
            size="card"
            config={config}
            levels={{CRITICAL: 2, HIGH: 7, MEDIUM: 0, LOW: 0}}
        />)
        expect(screen.getByTestId('run-data-severity-CRITICAL')).toHaveAttribute('data-tripped', 'true')
        expect(screen.getByTestId('run-data-severity-CRITICAL')).toHaveTextContent('≥ 1')
        expect(screen.getByTestId('run-data-severity-HIGH')).not.toHaveAttribute('data-tripped')
        expect(screen.getByTestId('run-data-thresholds')).toHaveTextContent('Warns at 5 High')
        expect(screen.getByTestId('run-data-thresholds')).toHaveTextContent('Fails at 1 Critical')
    })

    it('outlines no tile for a passing scan', () => {
        render(<FindingsValidationDataType size="card" config={config} levels={{CRITICAL: 0, HIGH: 1, MEDIUM: 0, LOW: 0}}/>)
        expect(screen.queryByText(/^≥/)).not.toBeInTheDocument()
    })

    it('counts the accepted and unknown findings apart', () => {
        render(<FindingsValidationDataType size="card" levels={{CRITICAL: 0, HIGH: 1, MEDIUM: 0, LOW: 0}} unknown={1} accepted={3}/>)
        expect(screen.getByTestId('run-data-thresholds')).toHaveTextContent('3 accepted · 1 unknown')
    })

    it('draws the counts as a bar, spelled out', () => {
        render(<FindingsValidationDataType size="card" levels={{CRITICAL: 2, HIGH: 7, MEDIUM: 0, LOW: 0}}/>)
        expect(screen.getByRole('img', {name: '2 critical, 7 high, 0 medium, 0 low'})).toBeInTheDocument()
    })
})

describe('CHMLValidationDataType run data', () => {

    it('names the severities inline, a zero one kept', () => {
        render(<CHMLValidationDataType levels={{CRITICAL: 0, HIGH: 3, MEDIUM: 11, LOW: 4}}/>)
        expect(screen.getByText('C 0')).toBeInTheDocument()
        expect(screen.getByText('H 3')).toBeInTheDocument()
        expect(screen.getByText('M 11')).toBeInTheDocument()
        expect(screen.getByText('L 4')).toBeInTheDocument()
    })

    it('shows the tiles on the card, with the tripped warning level', () => {
        render(<CHMLValidationDataType
            size="card"
            config={{warningLevel: {level: 'HIGH', value: 2}, failedLevel: {level: 'CRITICAL', value: 1}}}
            levels={{CRITICAL: 0, HIGH: 3, MEDIUM: 11, LOW: 4}}
        />)
        expect(screen.getByText('Issues by severity · 18')).toBeInTheDocument()
        expect(screen.getByTestId('run-data-severity-HIGH')).toHaveAttribute('data-tripped', 'true')
        expect(screen.getByTestId('run-data-severity-HIGH')).toHaveTextContent('≥ 2')
    })
})
