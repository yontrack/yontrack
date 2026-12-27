import {
    agentActionStatus,
    agentActionStatuses,
    badgeCount,
    expiresIn,
    parseUtc,
    requester
} from "@components/extension/ai/actions/agentActionsModel"

describe('agentActionsModel', () => {

    it('lists the statuses of an action', () => {
        expect(agentActionStatuses.map(it => it.value)).toEqual(
            ['PENDING', 'APPROVED', 'REJECTED', 'EXPIRED', 'EXECUTED', 'FAILED']
        )
        expect(agentActionStatus('EXECUTED').label).toBe('Executed')
        expect(agentActionStatus('UNKNOWN').label).toBe('UNKNOWN')
    })

    it('reads the dates of the API as UTC', () => {
        expect(parseUtc('2026-12-27T10:00:00').toISOString()).toBe('2026-12-27T10:00:00.000Z')
        expect(parseUtc('2026-12-27T10:00:00Z').toISOString()).toBe('2026-12-27T10:00:00.000Z')
        expect(parseUtc(null)).toBeNull()
    })

    it('says how long a pending action has left', () => {
        const now = Date.parse('2026-12-27T10:00:00Z')
        expect(expiresIn('2026-12-27T10:09:30', now)).toBe('in 9 min')
        expect(expiresIn('2026-12-27T10:00:30', now)).toBe('in less than a minute')
        expect(expiresIn('2026-12-27T09:59:00', now)).toBe('expired')
        expect(expiresIn('2026-12-27T13:00:00', now)).toBe('in 3 h')
        expect(expiresIn('2027-01-03T10:00:00', now)).toBe('in 7 days')
        expect(expiresIn(null, now)).toBe('')
    })

    it('shows the badge only when a channel is available and something is pending', () => {
        expect(badgeCount(undefined)).toBe(0)
        expect(badgeCount({available: false, pendingCount: 3})).toBe(0)
        expect(badgeCount({available: true, pendingCount: 0})).toBe(0)
        expect(badgeCount({available: true, pendingCount: 2})).toBe(2)
    })

    it('names the requester, with the owner of an agent', () => {
        expect(requester({agent: false, accountName: 'Alice'})).toBe('Alice')
        expect(requester({agent: true, accountName: 'Claude', owner: 'alice@example.com'}))
            .toBe('Claude (agent of alice@example.com)')
    })
})
