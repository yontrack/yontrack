import "@testing-library/jest-dom"
import {render, screen} from "@testing-library/react"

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
 * The medal of a promotion not granted in the branch builds view, failed or missing (#2280).
 */

jest.mock("../../../components/services/GraphQL", () => ({
    useQuery: (query, {initialData = null} = {}) => ({data: initialData, loading: false, error: null, finished: false}),
    callGraphQL: jest.fn(),
}))

import NotGrantedPromotionStep from "@components/branches/NotGrantedPromotionStep"
import {NotGrantedPromotionLevelTitle} from "@components/promotionLevels/NotGrantedPromotionLevel"

const build = {id: '10', name: '1.0.0'}
const silver = {id: '2', name: 'SILVER', image: false}

describe('the medal of a promotion not granted', () => {

    it('is drawn missing, and says so to assistive technologies', () => {
        render(<NotGrantedPromotionStep build={build} promotionLevel={silver} state="MISSING"/>)
        const trigger = screen.getByTestId('branch-promotion-level-trigger-10-2')
        expect(trigger).toHaveAttribute('aria-label', 'SILVER: missing')
        expect(trigger).toHaveClass('ot-promotion-not-granted')
        expect(trigger).not.toHaveClass('ot-promotion-failed')
        expect(screen.queryByTestId('branch-promotion-level-failed-badge-10-2')).toBeNull()
    })

    it('is drawn failed, with a badge which does not rely on colour alone', () => {
        render(<NotGrantedPromotionStep build={build} promotionLevel={silver} state="FAILED"/>)
        const trigger = screen.getByTestId('branch-promotion-level-trigger-10-2')
        expect(trigger).toHaveAttribute('aria-label', 'SILVER: failed')
        expect(trigger).toHaveClass('ot-promotion-failed')
        expect(screen.getByTestId('branch-promotion-level-failed-badge-10-2')).toHaveTextContent('✕')
    })

    it('is drawn blocked, with an hourglass badge, when a required validation is stuck (#2283)', () => {
        render(<NotGrantedPromotionStep build={build} promotionLevel={silver} state="BLOCKED"/>)
        const trigger = screen.getByTestId('branch-promotion-level-trigger-10-2')
        expect(trigger).toHaveAttribute('aria-label', 'SILVER: blocked')
        expect(trigger).toHaveClass('ot-promotion-blocked')
        expect(screen.getByTestId('branch-promotion-level-blocked-badge-10-2')).toBeInTheDocument()
        expect(screen.queryByTestId('branch-promotion-level-failed-badge-10-2')).toBeNull()
    })

    it('is drawn pending, without a badge, when a required validation is in flight (#2283)', () => {
        render(<NotGrantedPromotionStep build={build} promotionLevel={silver} state="PENDING"/>)
        const trigger = screen.getByTestId('branch-promotion-level-trigger-10-2')
        expect(trigger).toHaveAttribute('aria-label', 'SILVER: pending')
        expect(trigger).toHaveClass('ot-promotion-pending')
        expect(screen.queryByTestId('branch-promotion-level-blocked-badge-10-2')).toBeNull()
    })

    it('is drawn scheduled, with a clock badge, when a required validation waits for its scheduled run (#2284)', () => {
        render(<NotGrantedPromotionStep build={build} promotionLevel={silver} state="SCHEDULED"/>)
        const trigger = screen.getByTestId('branch-promotion-level-trigger-10-2')
        expect(trigger).toHaveAttribute('aria-label', 'SILVER: scheduled')
        expect(trigger).toHaveClass('ot-promotion-scheduled')
        expect(screen.getByTestId('branch-promotion-level-scheduled-badge-10-2')).toBeInTheDocument()
    })

    it('is drawn superseded, with an arrow badge, when the runs of a required validation went to a newer build (#2284)', () => {
        render(<NotGrantedPromotionStep build={build} promotionLevel={silver} state="SUPERSEDED"/>)
        const trigger = screen.getByTestId('branch-promotion-level-trigger-10-2')
        expect(trigger).toHaveAttribute('aria-label', 'SILVER: superseded')
        expect(trigger).toHaveClass('ot-promotion-superseded')
        expect(screen.getByTestId('branch-promotion-level-superseded-badge-10-2')).toBeInTheDocument()
        expect(screen.queryByTestId('branch-promotion-level-scheduled-badge-10-2')).toBeNull()
    })

    it('is drawn missing while its state is not known', () => {
        render(<NotGrantedPromotionStep build={build} promotionLevel={silver}/>)
        expect(screen.getByTestId('branch-promotion-level-trigger-10-2')).toHaveAttribute('aria-label', 'SILVER: missing')
    })
})

describe('the title of the popover of a promotion not granted', () => {

    it('shows the failed state', () => {
        render(<NotGrantedPromotionLevelTitle promotionLevel={silver} state="FAILED"/>)
        expect(screen.getByTestId('promotion-level-not-granted-state-2')).toHaveTextContent('Failed')
    })

    it('shows the missing state', () => {
        render(<NotGrantedPromotionLevelTitle promotionLevel={silver} state="MISSING"/>)
        expect(screen.getByTestId('promotion-level-not-granted-state-2')).toHaveTextContent('Missing')
    })

    it('shows the blocked and pending states (#2283)', () => {
        const {unmount} = render(<NotGrantedPromotionLevelTitle promotionLevel={silver} state="BLOCKED"/>)
        expect(screen.getByTestId('promotion-level-not-granted-state-2')).toHaveTextContent('Blocked')
        unmount()
        render(<NotGrantedPromotionLevelTitle promotionLevel={silver} state="PENDING"/>)
        expect(screen.getByTestId('promotion-level-not-granted-state-2')).toHaveTextContent('Pending')
    })

    it('shows the scheduled and superseded states (#2284)', () => {
        const {unmount} = render(<NotGrantedPromotionLevelTitle promotionLevel={silver} state="SCHEDULED"/>)
        expect(screen.getByTestId('promotion-level-not-granted-state-2')).toHaveTextContent('Scheduled')
        unmount()
        render(<NotGrantedPromotionLevelTitle promotionLevel={silver} state="SUPERSEDED"/>)
        expect(screen.getByTestId('promotion-level-not-granted-state-2')).toHaveTextContent('Superseded')
    })

    it('says "Not granted" when the state is not known', () => {
        render(<NotGrantedPromotionLevelTitle promotionLevel={silver}/>)
        expect(screen.getByTestId('promotion-level-not-granted-state-2')).toHaveTextContent('Not granted')
    })
})
