import "@testing-library/jest-dom"
import {render, screen, within} from "@testing-library/react"

// antd reads the responsive breakpoints; jsdom ships no `matchMedia`.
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

/**
 * The Promotions section of the build page (#2307): one row per promotion level of the branch, never
 * hidden, with the state of each level.
 */

const mockUseQuery = jest.fn()

jest.mock("../../../components/services/GraphQL", () => ({
    useQuery: (...args) => mockUseQuery(...args),
    useMutation: () => ({mutate: jest.fn(), loading: false, error: null}),
    callGraphQL: jest.fn(),
}))

import BuildContentPromotions from "@components/builds/BuildContentPromotions"

const authorizations = (promote) => [{name: 'build', action: 'promote', authorized: promote}]

const level = (id, name) => ({id: String(id), name, image: false, description: '', annotatedDescription: ''})

const run = (id, promotionLevel, time, user = 'alice') => ({
    id: String(id),
    creation: {time, user, actor: null},
    authorizations: [{name: 'promotion_run', action: 'delete', authorized: true}],
    description: '',
    annotatedDescription: '',
    promotionLevel: {id: promotionLevel.id, name: promotionLevel.name, fields: []},
    fieldValues: [],
})

const condition = (state, {validationStamps = [], promotionLevels = []} = {}) => ({
    state,
    validationStamps,
    promotionLevels,
})

const levels = [
    level(1, 'BRONZE'),
    level(2, 'FAILED-LEVEL'),
    level(3, 'BLOCKED-LEVEL'),
    level(4, 'PENDING-LEVEL'),
    level(5, 'SCHEDULED-LEVEL'),
    level(6, 'SUPERSEDED-LEVEL'),
    level(7, 'MISSING-LEVEL'),
    level(8, 'PLAIN-LEVEL'),
]

const conditions = {
    pl2: condition('FAILED', {
        validationStamps: [
            {passed: false, failed: true, expectation: null, lastRun: {id: 1}},
            {passed: false, failed: true, expectation: null, lastRun: {id: 2}},
            {passed: false, failed: false, expectation: null, lastRun: null},
        ]
    }),
    pl3: condition('BLOCKED', {validationStamps: [{passed: false, failed: false, expectation: 'STUCK', lastRun: null}]}),
    pl4: condition('PENDING', {validationStamps: [{passed: false, failed: false, expectation: 'RUNNING', lastRun: null}]}),
    pl5: condition('SCHEDULED', {validationStamps: [{passed: false, failed: false, expectation: 'SCHEDULED', lastRun: null}]}),
    pl6: condition('SUPERSEDED', {validationStamps: [{passed: false, failed: false, expectation: 'SUPERSEDED', lastRun: null}]}),
    pl7: condition('MISSING', {
        validationStamps: [{passed: true, failed: false, expectation: null, lastRun: {id: 3}}],
        promotionLevels: [{promotionRun: {id: 10}}],
    }),
    // Without auto promotion
    pl8: null,
}

const withData = ({promotionLevels = levels, promotionRuns, promote = true, levelConditions = conditions, conditionsError = null} = {}) => {
    const runs = promotionRuns ?? [run(10, promotionLevels[0], '2026-12-26T14:31:07Z')]
    mockUseQuery.mockImplementation((query) => {
        if (query.includes('BuildPromotionsConditions')) {
            if (conditionsError) {
                return {data: null, loading: false, finished: true, error: conditionsError}
            }
            return {data: {build: levelConditions}, loading: false, finished: true}
        }
        if (query.includes('query BuildPromotions(')) {
            return {
                data: {
                    build: {
                        id: '41',
                        authorizations: authorizations(promote),
                        branch: {promotionLevels},
                        promotionRuns: runs,
                    }
                },
                loading: false,
                finished: true,
            }
        }
        // Popovers, readiness, notification counts: not asked for
        return {data: null, loading: false, finished: false}
    })
}

beforeEach(() => {
    mockUseQuery.mockReset()
})

const renderSection = () => render(<BuildContentPromotions build={{id: '41'}}/>)

describe('Promotions section of the build page', () => {

    it('lists every promotion level of the branch, in the branch order, granted or not', () => {
        withData()
        renderSection()
        const rows = within(screen.getByTestId('build-promotions')).getAllByRole('listitem')
        expect(rows.map(row => row.getAttribute('data-testid'))).toEqual(
            levels.map(it => `build-promotion-row-${it.id}`)
        )
        expect(screen.getByTestId('promotions-count')).toHaveTextContent('1 / 8 granted')
    })

    it('lists every level of a long ladder, without any "show more"', () => {
        const many = Array.from({length: 20}, (_, i) => level(100 + i, `LEVEL-${i}`))
        const levelConditions = Object.fromEntries(many.map(it => [`pl${it.id}`, condition('MISSING')]))
        withData({promotionLevels: many, promotionRuns: [], levelConditions})
        renderSection()
        many.forEach(it => expect(screen.getByTestId(`build-promotion-row-${it.id}`)).toBeVisible())
        expect(screen.queryByText(/show more/i)).toBeNull()
    })

    it('names each level by a link to its page', () => {
        withData()
        renderSection()
        expect(screen.getByTestId('build-promotion-name-2')).toHaveAttribute('href', '/promotionLevel/2')
        expect(screen.getByTestId('build-promotion-name-2')).toHaveTextContent('FAILED-LEVEL')
    })

    it('shows a granted level with its medal, its status, its date and who promoted it', () => {
        withData()
        renderSection()
        const row = screen.getByTestId('build-promotion-row-1')
        expect(row).toHaveClass('promotion-run-pl-1')
        expect(screen.getByTestId('build-promotion-run-trigger-1')).toHaveAttribute('aria-label', 'BRONZE: granted, show the promotion')
        expect(screen.getByTestId('build-promotion-status-1')).toHaveTextContent('Granted')
        expect(screen.getByTestId('build-promotion-fact-1')).toHaveTextContent('by alice')
        expect(screen.getByTestId('build-promote-41-1')).toHaveAttribute('aria-label', 'Promote again to BRONZE')
        expect(screen.getByTestId('build-promotion-delete-10')).toHaveAttribute('aria-label', 'Delete this promotion to BRONZE')
    })

    it('shows the latest run of a level promoted several times, and how many there are', () => {
        withData({
            promotionRuns: [
                run(10, levels[0], '2026-12-25T10:00:00Z', 'alice'),
                run(11, levels[0], '2026-12-26T10:00:00Z', 'bob'),
            ]
        })
        renderSection()
        expect(screen.getByTestId('build-promotion-fact-1')).toHaveTextContent('by bob · 2 promotions')
        expect(screen.getByTestId('build-promotion-delete-11')).toBeInTheDocument()
        expect(screen.queryByTestId('build-promotion-delete-10')).toBeNull()
        expect(screen.getAllByTestId(/^build-promotion-row-1$/)).toHaveLength(1)
    })

    it.each([
        ['2', 'FAILED', 'Failed', 'ot-promotion-failed', 'failed', '2 failed · 1 not run'],
        ['3', 'BLOCKED', 'Blocked', 'ot-promotion-blocked', 'blocked', '1 stuck'],
        ['4', 'PENDING', 'Pending', 'ot-promotion-pending', null, '1 running'],
        ['5', 'SCHEDULED', 'Scheduled', 'ot-promotion-scheduled', 'scheduled', '1 scheduled'],
        ['6', 'SUPERSEDED', 'Superseded', 'ot-promotion-superseded', 'superseded', '1 superseded'],
    ])('shows a level %s not granted, %s, with the medal of the branch view, its status in words and a short fact', (id, state, label, className, badge, fact) => {
        withData()
        renderSection()
        const trigger = screen.getByTestId(`build-promotion-level-trigger-${id}`)
        expect(trigger).toHaveClass('ot-promotion-not-granted')
        expect(trigger).toHaveClass(className)
        expect(trigger.getAttribute('aria-label')).toContain(`: ${label.toLowerCase()}`)
        expect(screen.getByTestId(`build-promotion-status-${id}`)).toHaveTextContent(label)
        expect(screen.getByTestId(`build-promotion-fact-${id}`)).toHaveTextContent(fact)
        if (badge) {
            expect(screen.getByTestId(`build-promotion-level-${badge}-badge-${id}`)).toBeInTheDocument()
        }
        expect(screen.getByTestId(`build-promote-41-${id}`)).toHaveAttribute('aria-label', `Promote to ${levels[Number(id) - 1].name}`)
        expect(screen.getByTestId(`build-readiness-pl-${id}`)).toBeInTheDocument()
    })

    it('shows a missing level, and tints its promote action when all its conditions are met', () => {
        withData()
        renderSection()
        const trigger = screen.getByTestId('build-promotion-level-trigger-7')
        expect(trigger).toHaveClass('ot-promotion-not-granted')
        expect(trigger).not.toHaveClass('ot-promotion-failed')
        expect(screen.getByTestId('build-promotion-status-7')).toHaveTextContent('Missing')
        expect(screen.getByTestId('build-promote-41-7')).toHaveClass('ot-build-promotion-action-ready')
        expect(screen.getByTestId('build-promote-41-2')).not.toHaveClass('ot-build-promotion-action-ready')
    })

    it('shows a level without auto promotion as "Not granted"', () => {
        withData()
        renderSection()
        expect(screen.getByTestId('build-promotion-status-8')).toHaveTextContent('Not granted')
        expect(screen.getByTestId('build-promotion-level-trigger-8')).toHaveAttribute('aria-label', 'PLAIN-LEVEL: not granted, show the conditions')
        expect(screen.queryByTestId('build-promotion-fact-8')).toBeNull()
    })

    it('offers no promote action to a user who may not promote', () => {
        withData({promote: false})
        renderSection()
        expect(screen.queryByTestId(/^build-promote-41-/)).toBeNull()
        // ... and still lists every level
        levels.forEach(it => expect(screen.getByTestId(`build-promotion-row-${it.id}`)).toBeInTheDocument())
    })

    it('cannot be collapsed', () => {
        withData()
        renderSection()
        expect(screen.queryByTestId('promotions-toggle')).toBeNull()
    })

    it('reads the levels as not granted, without waiting forever, when their conditions cannot be loaded', () => {
        withData({conditionsError: 'Server error'})
        renderSection()
        for (const pl of levels.slice(1)) {
            expect(screen.getByTestId(`build-promotion-status-${pl.id}`)).toHaveTextContent('Not granted')
        }
    })

    it('loads the levels again when the build is validated or promoted elsewhere on the page', () => {
        withData()
        renderSection()
        const promotionsCall = mockUseQuery.mock.calls.find(([query]) => query.includes('query BuildPromotions('))
        // The build ID, the local reloads, and the page events
        expect(promotionsCall[1].deps).toHaveLength(3)
    })
})
