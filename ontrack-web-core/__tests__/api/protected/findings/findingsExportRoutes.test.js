/**
 * @jest-environment node
 */
/*
 * The routes of the UI through which the browser downloads the export of the findings of a project
 * or of a build (#2300): they carry the token of the session, and the format and the filter of the
 * page, as a query string, to the REST end points.
 */
jest.mock("../../../../app/api/protected/backend", () => ({
    backend: {url: "http://backend"},
    getAccessToken: jest.fn(async () => "token"),
}))

import {GET as GET_PROJECT} from "../../../../app/api/protected/downloads/findings/project/[id]/export/route"
import {GET as GET_BUILD} from "../../../../app/api/protected/downloads/findings/builds/[id]/export/route"

describe("findings export routes", () => {

    const originalFetch = global.fetch

    afterEach(() => {
        global.fetch = originalFetch
    })

    it("forwards the format and the filter of a project with the token of the session", async () => {
        global.fetch = jest.fn(async () => new Response("{}", {
            status: 200,
            headers: {
                'Content-Type': 'application/sarif+json',
                'Content-Disposition': 'attachment; filename="findings-p-20261226-103000.sarif"',
                'X-Content-Type-Options': 'nosniff',
                'X-Yontrack-Export-Truncated': 'false',
            },
        }))
        const response = await GET_PROJECT(
            new Request("http://localhost/api/protected/downloads/findings/project/12/export?format=sarif&severity=HIGH&branch=main&sort=EXPOSED_FOR"),
            {params: Promise.resolve({id: "12"})},
        )
        expect(global.fetch).toHaveBeenCalledWith(
            "http://backend/rest/extension/findings/project/12/export?format=sarif&severity=HIGH&branch=main&sort=EXPOSED_FOR",
            expect.objectContaining({headers: {Authorization: "Bearer token"}}),
        )
        expect(response.status).toBe(200)
        expect(response.headers.get('content-type')).toBe('application/sarif+json')
        expect(response.headers.get('content-disposition')).toBe('attachment; filename="findings-p-20261226-103000.sarif"')
        expect(response.headers.get('x-content-type-options')).toBe('nosniff')
        expect(response.headers.get('x-yontrack-export-truncated')).toBe('false')
    })

    it("forwards the format and the filter of a build", async () => {
        global.fetch = jest.fn(async () => new Response("<!DOCTYPE html>", {status: 200}))
        await GET_BUILD(
            new Request("http://localhost/api/protected/downloads/findings/builds/42/export?format=html&newOnly=true"),
            {params: Promise.resolve({id: "42"})},
        )
        expect(global.fetch).toHaveBeenCalledWith(
            "http://backend/rest/extension/findings/build/42/export?format=html&newOnly=true",
            expect.anything(),
        )
    })

    it("rejects anything but an ID", async () => {
        global.fetch = jest.fn()
        const response = await GET_BUILD(
            new Request("http://localhost/api/protected/downloads/findings/builds/x/export?format=csv"),
            {params: Promise.resolve({id: "../../admin"})},
        )
        expect(response.status).toBe(400)
        expect(global.fetch).not.toHaveBeenCalled()
    })

    it("passes a refusal of the backend on", async () => {
        global.fetch = jest.fn(async () => new Response(null, {status: 403, statusText: "Forbidden"}))
        const response = await GET_PROJECT(
            new Request("http://localhost/api/protected/downloads/findings/project/12/export?format=csv"),
            {params: Promise.resolve({id: "12"})},
        )
        expect(response.status).toBe(403)
    })
})
