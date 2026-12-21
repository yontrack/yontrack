import "@testing-library/jest-dom"
import {render, screen} from "@testing-library/react"
import ValidationRunData from "@components/framework/validation-run-data/ValidationRunData"

/**
 * The dispatcher of the run data displays (#2279)
 */

const CHML = 'net.nemerosa.ontrack.extension.general.validation.CHMLValidationDataType'
const data = {descriptor: {id: CHML}, data: {levels: {CRITICAL: 2, HIGH: 0, MEDIUM: 0, LOW: 0}}}
const config = {warningLevel: {level: 'HIGH', value: 5}, failedLevel: {level: 'CRITICAL', value: 1}}

describe('ValidationRunData', () => {

    it('shows the inline form by default', async () => {
        render(<ValidationRunData data={data}/>)
        expect(await screen.findByText('C 2')).toBeInTheDocument()
    })

    it('shows the card form, with the config of the stamp', async () => {
        render(<ValidationRunData data={data} size="card" dataType={{descriptor: {id: CHML}, config}}/>)
        expect(await screen.findByText('Fails at 1 Critical')).toBeInTheDocument()
    })

    it('ignores the config of a stamp whose type is not the one of the run', async () => {
        render(<ValidationRunData data={data} size="card" dataType={{descriptor: {id: 'other'}, config}}/>)
        expect(await screen.findByText('Issues by severity · 2')).toBeInTheDocument()
        expect(screen.queryByText('Fails at 1 Critical')).not.toBeInTheDocument()
    })

    it('shows nothing without data', () => {
        const {container} = render(<ValidationRunData data={null}/>)
        expect(container).toBeEmptyDOMElement()
    })
})
