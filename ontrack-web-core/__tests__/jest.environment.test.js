// The Jest tests run on jsdom 31 or later, the first line on parse5 8, which fixes CVE-2026-133245
// (#2289). jest-environment-jsdom 30 still bundles jsdom 26 (parse5 7): the environment is ours,
// built on @jest/environment-jsdom-abstract, so that the jsdom version is the one we declare.
describe('Jest environment', () => {
    it('runs on jsdom 31 or later', () => {
        const match = /jsdom\/(\d+)\./.exec(navigator.userAgent)
        expect(match).not.toBeNull()
        expect(Number(match[1])).toBeGreaterThanOrEqual(31)
    })

    it('still provides the polyfills of jest.setup.js', () => {
        expect(window.ResizeObserver).toBeDefined()
        expect(window.MessageChannel).toBeDefined()
    })
})
