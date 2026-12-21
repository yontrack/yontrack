import "@testing-library/jest-dom"
import {render, screen} from "@testing-library/react"
import TestSummaryValidationDataType
    from "@components/framework/validation-run-data/general.validation.TestSummaryValidationDataType"
import ThresholdNumberValidationDataType
    from "@components/framework/validation-run-data/general.validation.ThresholdNumberValidationDataType"
import ThresholdPercentageValidationDataType
    from "@components/framework/validation-run-data/general.validation.ThresholdPercentageValidationDataType"
import FractionValidationDataType
    from "@components/framework/validation-run-data/general.validation.FractionValidationDataType"

/**
 * The run data of tests and of values with thresholds (#2279)
 */

describe('TestSummaryValidationDataType', () => {

    it('spells out the failed and skipped tests inline, the total apart', () => {
        render(<TestSummaryValidationDataType passed={1184} skipped={12} failed={3} total={1199}/>)
        expect(screen.getByText('3 failed · 12 skipped · 1,199 tests')).toBeInTheDocument()
        expect(screen.getByRole('img', {name: '1184 passed, 12 skipped, 3 failed'})).toBeInTheDocument()
    })

    it('says when all the tests passed', () => {
        render(<TestSummaryValidationDataType passed={412} skipped={0} failed={0} total={412}/>)
        expect(screen.getByText('All 412 passed')).toBeInTheDocument()
    })

    it('says when no test ran', () => {
        render(<TestSummaryValidationDataType passed={0} skipped={0} failed={0} total={0}/>)
        expect(screen.getByText('No tests ran')).toBeInTheDocument()
    })

    it('shows the pass rate, the counts and the config on the card', () => {
        render(<TestSummaryValidationDataType
            size="card"
            passed={1184} skipped={12} failed={3} total={1199}
            config={{warningIfSkipped: true, failWhenNoResults: false}}
        />)
        expect(screen.getByText('Tests · 1,199')).toBeInTheDocument()
        expect(screen.getByTestId('run-data-big')).toHaveTextContent('98.7%passed')
        expect(screen.getByText('1,184 passed')).toBeInTheDocument()
        expect(screen.getByText('12 skipped')).toBeInTheDocument()
        expect(screen.getByText('3 failed')).toBeInTheDocument()
        expect(screen.getByTestId('run-data-thresholds')).toHaveTextContent('Warns on skipped tests')
        expect(screen.getByTestId('run-data-thresholds')).toHaveTextContent('Fails on any failure')
        expect(screen.getByTestId('run-data-thresholds')).not.toHaveTextContent('without results')
    })
})

describe('ThresholdNumberValidationDataType', () => {

    const config = {warningThreshold: 20, failureThreshold: 30, okIfGreater: false}

    it('shows the value inline', () => {
        render(<ThresholdNumberValidationDataType value={27} config={config}/>)
        expect(screen.getByText('27')).toBeInTheDocument()
    })

    it('draws the value against its thresholds on the card, with the direction', () => {
        render(<ThresholdNumberValidationDataType size="card" value={27} config={config}/>)
        expect(screen.getByTestId('run-data-big')).toHaveTextContent('27lower is better')
        expect(screen.getByRole('img', {name: '27 — Warns above 20 · Fails above 30'})).toBeInTheDocument()
        expect(screen.getByTestId('run-data-thresholds')).toHaveTextContent('Warns above 20')
    })

    it('shows only the value on the card without a config', () => {
        render(<ThresholdNumberValidationDataType size="card" value={27}/>)
        expect(screen.getByTestId('run-data-big')).toHaveTextContent('27')
        expect(screen.queryByTestId('run-data-gauge')).not.toBeInTheDocument()
    })
})

describe('ThresholdPercentageValidationDataType', () => {

    const config = {warningThreshold: 70, failureThreshold: 50, okIfGreater: true}

    it('shows the percentage inline, with a bar', () => {
        render(<ThresholdPercentageValidationDataType value={64} config={config}/>)
        expect(screen.getByText('64%')).toBeInTheDocument()
        expect(screen.getByRole('img', {name: '64%'})).toBeInTheDocument()
    })

    it('draws the gauge on a 0-100 scale on the card', () => {
        render(<ThresholdPercentageValidationDataType size="card" value={64} config={config}/>)
        expect(screen.getByTestId('run-data-big')).toHaveTextContent('64%higher is better')
        expect(screen.getByRole('img', {name: '64% — Warns below 70% · Fails below 50%'})).toBeInTheDocument()
    })
})

describe('FractionValidationDataType', () => {

    const config = {warningThreshold: 80, failureThreshold: 60, okIfGreater: true}

    it('shows the fraction and its percentage inline', () => {
        render(<FractionValidationDataType numerator={42} denominator={50} config={config}/>)
        expect(screen.getByText('42 / 50')).toBeInTheDocument()
        expect(screen.getByText('84%')).toBeInTheDocument()
    })

    it('draws the percentage against the thresholds on the card', () => {
        render(<FractionValidationDataType size="card" numerator={42} denominator={50} config={config}/>)
        expect(screen.getByTestId('run-data-big')).toHaveTextContent('42 / 5084%')
        expect(screen.getByRole('img', {name: '84% — Warns below 80% · Fails below 60%'})).toBeInTheDocument()
    })

    it('copes with an empty fraction', () => {
        render(<FractionValidationDataType numerator={0} denominator={0}/>)
        expect(screen.getByText('0 / 0')).toBeInTheDocument()
    })
})
