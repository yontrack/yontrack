import {
    allConditionsMet,
    buildPromotionRows,
    GRANTED,
    NOT_GRANTED,
    notGrantedFact
} from "@components/builds/promotions/buildPromotionRows"

const bronze = {id: '1', name: 'BRONZE'}
const silver = {id: '2', name: 'SILVER'}
const gold = {id: '3', name: 'GOLD'}

const run = (id, promotionLevel, time) => ({id, promotionLevel: {id: promotionLevel.id}, creation: {time}})

describe('rows of the Promotions section of the build page (#2307)', () => {

    it('has one row per level, in the branch order, whatever the order of the runs', () => {
        const rows = buildPromotionRows({
            promotionLevels: [bronze, silver, gold],
            promotionRuns: [run(20, gold, '2026-12-26T10:00:00Z'), run(10, bronze, '2026-12-25T10:00:00Z')],
            conditions: {2: {state: 'FAILED'}},
        })
        expect(rows.map(it => it.promotionLevel.name)).toEqual(['BRONZE', 'SILVER', 'GOLD'])
        expect(rows.map(it => it.status)).toEqual([GRANTED, 'FAILED', GRANTED])
    })

    it('puts the latest run of a level first', () => {
        const [row] = buildPromotionRows({
            promotionLevels: [bronze],
            promotionRuns: [run(10, bronze, '2026-12-25T10:00:00Z'), run(11, bronze, '2026-12-26T10:00:00Z')],
        })
        expect(row.latestRun.id).toBe(11)
        expect(row.runs.map(it => it.id)).toEqual([11, 10])
    })

    it('says "not granted" for a level without auto promotion, and nothing while its state is not known', () => {
        const rows = buildPromotionRows({
            promotionLevels: [bronze, silver],
            promotionRuns: [],
            conditions: {1: null},
        })
        expect(rows.map(it => it.status)).toEqual([NOT_GRANTED, undefined])
    })

    it('never leaves a level out', () => {
        const levels = Array.from({length: 30}, (_, i) => ({id: String(i), name: `L${i}`}))
        expect(buildPromotionRows({promotionLevels: levels, promotionRuns: []})).toHaveLength(30)
    })
})

describe('the short fact of a level not granted', () => {

    it('counts the failed, the expected and the validations not run, and the missing promotions', () => {
        expect(notGrantedFact({
            validationStamps: [
                {failed: true, lastRun: {id: 1}},
                {failed: true, lastRun: {id: 2}},
                {expectation: 'RUNNING', lastRun: null},
                {lastRun: null},
                {passed: true, lastRun: {id: 3}},
            ],
            promotionLevels: [{promotionRun: null}, {promotionRun: {id: 1}}],
        })).toBe('2 failed · 1 running · 1 not run · 1 promotion missing')
    })

    it('says nothing when nothing is left, or nothing is known', () => {
        expect(notGrantedFact({validationStamps: [{passed: true, lastRun: {id: 1}}], promotionLevels: []})).toBeNull()
        expect(notGrantedFact(null)).toBeNull()
    })

    it('tells when all the conditions are met', () => {
        expect(allConditionsMet({validationStamps: [{passed: true}], promotionLevels: [{promotionRun: {id: 1}}]})).toBe(true)
        expect(allConditionsMet({validationStamps: [{passed: false}], promotionLevels: []})).toBe(false)
        expect(allConditionsMet({validationStamps: [], promotionLevels: []})).toBe(false)
        expect(allConditionsMet(null)).toBe(false)
    })
})
