import "@testing-library/jest-dom"
import {render, screen} from "@testing-library/react"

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

import ChangesSinceEntry from "@components/branches/changelog/ChangesSinceEntry"

const promotionLevel = {id: 7, name: 'BRONZE', image: false}

const resolvedPromotion = {
    key: 'promotion-7',
    group: 'promotion',
    label: 'Last BRONZE',
    promotionLevel,
    filter: {withPromotionLevel: 'BRONZE'},
    build: {id: 104, name: '1.4.4', creation: {time: '2026-12-19T10:00:00Z'}},
    distance: 2,
}

describe('an entry of the "Changes since" menu', () => {

    it('shows the promotion badge at 20px, in the 24px icon slot', () => {
        render(<ChangesSinceEntry entry={resolvedPromotion}/>)
        const slot = screen.getByTestId('changes-since-icon-promotion-7')
        expect(slot).toHaveStyle({width: '24px'})
        const badge = screen.getByTestId('promotion-level-icon-7')
        expect(slot).toContainElement(badge)
        expect(badge).toHaveStyle({width: '20px', height: '20px'})
    })

    it('keeps the badge in colour when the promotion resolves to a build', () => {
        render(<ChangesSinceEntry entry={resolvedPromotion}/>)
        expect(screen.getByTestId('promotion-level-icon-7')).not.toHaveStyle({filter: 'grayscale(1)'})
    })

    it('dims the badge of a promotion with no build before the selected one', () => {
        const {build, distance, ...unresolved} = resolvedPromotion
        const unavailable = {...unresolved, disabledReason: 'none before this build'}
        render(<ChangesSinceEntry entry={unavailable}/>)
        expect(screen.getByTestId('promotion-level-icon-7')).toHaveStyle({filter: 'grayscale(1)'})
        expect(screen.getByTestId('changes-since-promotion-7')).toHaveTextContent('none before this build')
    })

})
