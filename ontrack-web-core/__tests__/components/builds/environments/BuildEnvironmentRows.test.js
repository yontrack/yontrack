import "@testing-library/jest-dom"
import {fireEvent, render, screen} from "@testing-library/react"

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

// `SlotAdmissionRuleSummary` goes through `Dynamic`, whose webpack context does not exist under Jest.
jest.mock("../../../../components/extension/environments/SlotAdmissionRuleSummary", () => ({
    __esModule: true,
    default: ({ruleId}) => <span>{ruleId}</span>,
}))

jest.mock("next/link", () => ({__esModule: true, default: ({href, children, ...rest}) => <a href={href} {...rest}>{children}</a>}))

import BuildEnvironmentRows from "@components/builds/environments/BuildEnvironmentRows"
import {deployedCount, otherDeployedBuild} from "@components/builds/environments/environmentRowsModel"

const entry = (name, order, state, {nonEligibleRules = [], pipeline = null, lastDeployedPipeline = null} = {}) => ({
    state,
    nonEligibleRules,
    pipeline,
    slot: {
        id: `slot-${name}`,
        qualifier: '',
        environment: {id: `env-${name}`, name, order, image: false},
        project: {id: 1, name: 'petclinic'},
        lastDeployedPipeline,
    },
})

describe('the environments of the build page', () => {

    it('draws one row per slot, in the order it was given', () => {
        render(<BuildEnvironmentRows journey={[
            entry('staging', 10, 'SUPERSEDED'),
            entry('production', 20, 'DEPLOYED'),
        ]}/>)
        const rows = screen.getAllByTestId(/^build-environment-row-/)
        expect(rows.map(row => row.getAttribute('data-testid')))
            .toEqual(['build-environment-row-slot-staging', 'build-environment-row-slot-production'])
    })

    it('says first of all whether this build is deployed in each slot', () => {
        render(<BuildEnvironmentRows journey={[
            entry('dev', 5, 'DEPLOYED', {pipeline: {id: 7, number: 3, status: 'DONE'}}),
            entry('staging', 10, 'SUPERSEDED'),
            entry('qa', 15, 'IN_PROGRESS'),
            entry('uat', 18, 'ELIGIBLE'),
            entry('production', 20, 'NOT_ELIGIBLE'),
        ]}/>)
        expect(screen.getByTestId('build-environment-state-slot-dev')).toHaveTextContent('Deployed')
        expect(screen.getByTestId('build-environment-detail-slot-dev')).toHaveTextContent('this build is running here · deployment #3')
        expect(screen.getByTestId('build-environment-row-slot-dev')).toHaveClass('ot-build-environment-row-deployed')
        expect(screen.getByTestId('build-environment-state-slot-staging')).toHaveTextContent('Not deployed')
        expect(screen.getByTestId('build-environment-detail-slot-staging')).toHaveTextContent('replaced by a newer build')
        expect(screen.getByTestId('build-environment-state-slot-qa')).toHaveTextContent('Deploying')
        expect(screen.getByTestId('build-environment-state-slot-uat')).toHaveTextContent('Not deployed')
        expect(screen.getByTestId('build-environment-detail-slot-uat')).toHaveTextContent('can be deployed')
        expect(screen.getByTestId('build-environment-state-slot-production')).toHaveTextContent('Not deployed')
        for (const name of ['staging', 'qa', 'uat', 'production']) {
            expect(screen.getByTestId(`build-environment-row-slot-${name}`)).not.toHaveClass('ot-build-environment-row-deployed')
        }
    })

    it('links a deployed slot to its deployment', () => {
        render(<BuildEnvironmentRows journey={[
            entry('production', 20, 'DEPLOYED', {pipeline: {id: 7, number: 3, status: 'DONE'}}),
        ]}/>)
        expect(screen.getByTestId('build-environment-pipeline-slot-production'))
            .toHaveAttribute('href', '/extension/environments/pipeline/7')
    })

    it('keeps the environments which refuse the build, with the number of refusing rules', () => {
        render(<BuildEnvironmentRows journey={[
            entry('production', 20, 'NOT_ELIGIBLE', {
                nonEligibleRules: [{id: 'r1', name: 'gold', ruleId: 'promotion', ruleConfig: {}}],
            }),
        ]}/>)
        expect(screen.getByTestId('build-environment-detail-slot-production')).toHaveTextContent('not eligible (1 rule)')
    })

    it('draws the environment icon on every row', () => {
        render(<BuildEnvironmentRows journey={[entry('production', 20, 'DEPLOYED')]}/>)
        expect(screen.getByRole('img', {name: 'production'})).toBeVisible()
    })

    it('hands the clicked slot to its caller', () => {
        const onSlotClick = jest.fn()
        const theEntry = entry('production', 20, 'DEPLOYED')
        render(<BuildEnvironmentRows journey={[theEntry]} onSlotClick={onSlotClick}/>)
        fireEvent.click(screen.getByTestId('journey-chip-slot-production'))
        expect(onSlotClick).toHaveBeenCalledWith(theEntry.slot)
    })

    it('offers "What\'s missing" on every slot the build has not reached, when given the build', () => {
        render(<BuildEnvironmentRows build={{id: '42'}} journey={[
            entry('dev', 5, 'DEPLOYED'),
            entry('staging', 10, 'SUPERSEDED'),
            entry('qa', 15, 'IN_PROGRESS'),
            entry('uat', 18, 'ELIGIBLE'),
            entry('production', 20, 'NOT_ELIGIBLE'),
        ]}/>)
        const controls = screen.getAllByTestId(/^build-readiness-slot-/)
        expect(controls.map(control => control.getAttribute('data-testid'))).toEqual([
            'build-readiness-slot-slot-qa',
            'build-readiness-slot-slot-uat',
            'build-readiness-slot-slot-production',
        ])
    })

    it('offers no "What\'s missing" without the build', () => {
        render(<BuildEnvironmentRows journey={[entry('production', 20, 'NOT_ELIGIBLE')]}/>)
        expect(screen.queryByTestId(/^build-readiness-slot-/)).not.toBeInTheDocument()
    })

    it('says so when the project has no slot at all', () => {
        render(<BuildEnvironmentRows journey={[]}/>)
        expect(screen.getByTestId('build-journey-empty'))
            .toHaveTextContent('This project has no deployment slot.')
    })

    it('says the journey could not be loaded when the query failed, not that there is no slot', () => {
        render(<BuildEnvironmentRows journey={null} error="Expected a rule of type versionPattern"/>)
        expect(screen.getByTestId('build-journey-error')).toHaveTextContent('Could not load the environments.')
        expect(screen.queryByTestId('build-journey-empty')).not.toBeInTheDocument()
    })

    it('counts the slots holding the build', () => {
        expect(deployedCount([
            entry('dev', 5, 'DEPLOYED'),
            entry('staging', 10, 'SUPERSEDED'),
            entry('production', 20, 'DEPLOYED'),
        ])).toEqual({deployed: 2, total: 3})
        expect(deployedCount(null)).toEqual({deployed: 0, total: 0})
    })

    const deployedThere = (id, name, number) => ({id: `p-${id}`, number, build: {id, name, displayName: null, releaseProperty: null}})

    it('shows which build a slot holds now when it is not this one', () => {
        render(<BuildEnvironmentRows build={{id: 42}} journey={[
            entry('production', 20, 'ELIGIBLE', {lastDeployedPipeline: deployedThere(40, '1.4.4', 3)}),
        ]}/>)
        const current = screen.getByTestId('build-environment-current-slot-production')
        expect(current).toHaveTextContent('1.4.4 (#3)')
        expect(screen.getByRole('link', {name: '1.4.4'})).toHaveAttribute('href', '/build/40')
    })

    it('does not repeat the build of the page as the one a slot holds', () => {
        render(<BuildEnvironmentRows build={{id: 42}} journey={[
            entry('production', 20, 'DEPLOYED', {lastDeployedPipeline: deployedThere(42, '1.4.6', 5)}),
            entry('staging', 10, 'ELIGIBLE'),
        ]}/>)
        expect(screen.getByTestId('build-environment-current-slot-production')).toHaveTextContent('this build')
        expect(screen.getByTestId('build-environment-current-slot-staging')).toHaveTextContent('nothing deployed')
    })

    it('finds the other build deployed in a slot', () => {
        const other = deployedThere(40, '1.4.4', 3)
        expect(otherDeployedBuild(entry('p', 1, 'SUPERSEDED', {lastDeployedPipeline: other}), {id: 42}))
            .toEqual({build: other.build, pipeline: other})
        expect(otherDeployedBuild(entry('p', 1, 'DEPLOYED', {lastDeployedPipeline: other}), {id: 42})).toBeNull()
        expect(otherDeployedBuild(entry('p', 1, 'ELIGIBLE'), {id: 42})).toBeNull()
        expect(otherDeployedBuild(entry('p', 1, 'ELIGIBLE', {lastDeployedPipeline: deployedThere(42, 'x', 1)}), {id: '42'})).toBeNull()
    })
})
