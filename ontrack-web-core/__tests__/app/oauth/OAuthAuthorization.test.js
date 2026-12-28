import "@testing-library/jest-dom"
import {act, fireEvent, render, screen, waitFor} from "@testing-library/react"
import OAuthAuthorization from "@/app/(auth)/oauth/authorize/OAuthAuthorization"

const mockUseQuery = jest.fn()
const mockCallGraphQL = jest.fn()
const mockSendBrowserTo = jest.fn()

jest.mock("../../../components/services/GraphQL", () => ({
    useQuery: (...args) => mockUseQuery(...args),
    callGraphQL: (...args) => mockCallGraphQL(...args),
}))

jest.mock("../../../components/extension/mcp/oauth/oauthNavigation", () => ({
    sendBrowserTo: (...args) => mockSendBrowserTo(...args),
}))

const input = {
    clientId: 'https://claude.ai/oauth/mcp-client.json',
    redirectUri: 'https://claude.ai/api/mcp/auth_callback',
    responseType: 'code',
    codeChallenge: 'challenge',
    codeChallengeMethod: 'S256',
    scope: null,
    resource: null,
    state: 'xyz',
}

const request = ({alreadyGranted = false} = {}) => ({
    client: {
        clientId: 'https://claude.ai/oauth/mcp-client.json',
        kind: 'CIMD',
        name: 'Claude',
        clientUri: 'https://claude.ai',
        logoUri: null,
    },
    redirectUri: 'https://claude.ai/api/mcp/auth_callback',
    redirectHost: 'claude.ai',
    scope: 'mcp',
    resource: 'https://yontrack.example.com/mcp',
    alreadyGranted,
})

const checked = (check) => mockUseQuery.mockReturnValue({data: check, loading: false, finished: true, error: null})

/**
 * The consent page of the MCP clients (#2314): what it shows, and where it sends the browser.
 */
describe('OAuthAuthorization', () => {

    beforeEach(() => {
        mockUseQuery.mockReset()
        mockCallGraphQL.mockReset()
        mockSendBrowserTo.mockReset()
    })

    it('checks the request it was given', () => {
        checked({request: request(), error: null})
        render(<OAuthAuthorization input={input}/>)
        expect(mockUseQuery.mock.calls[0][1].variables).toEqual({input})
    })

    it('shows the client, the host it sends back to, and what it may do', () => {
        checked({request: request(), error: null})
        render(<OAuthAuthorization input={input}/>)
        expect(screen.getByRole('heading', {level: 1})).toHaveTextContent('Authorize Claude')
        expect(screen.getByTestId('oauth-redirect-host')).toHaveTextContent('claude.ai')
        expect(screen.getByTestId('oauth-redirect-uri')).toHaveTextContent('https://claude.ai/api/mcp/auth_callback')
        expect(screen.getByText('as you, with your rights')).toBeInTheDocument()
        expect(screen.getByRole('link', {name: /MCP write mode/})).toHaveAttribute('href', '/core/admin/userProfile')
        expect(screen.getByRole('button', {name: 'Approve Claude'})).toBeEnabled()
        expect(screen.getByRole('button', {name: 'Deny Claude'})).toBeEnabled()
        expect(mockSendBrowserTo).not.toHaveBeenCalled()
    })

    it('sends the browser to the code once approved', async () => {
        checked({request: request(), error: null})
        mockCallGraphQL.mockResolvedValue({
            approveMCPOAuthAuthorization: {errors: [], redirectUri: 'https://claude.ai/api/mcp/auth_callback?code=ytac_1&state=xyz', error: null},
        })
        render(<OAuthAuthorization input={input}/>)
        await act(async () => fireEvent.click(screen.getByRole('button', {name: 'Approve Claude'})))
        expect(mockCallGraphQL.mock.calls[0][0].query).toContain('approveMCPOAuthAuthorization')
        expect(mockCallGraphQL.mock.calls[0][0].variables).toEqual({input})
        expect(mockSendBrowserTo).toHaveBeenCalledWith('https://claude.ai/api/mcp/auth_callback?code=ytac_1&state=xyz')
    })

    it('sends the browser back with access_denied once denied', async () => {
        checked({request: request(), error: null})
        mockCallGraphQL.mockResolvedValue({
            denyMCPOAuthAuthorization: {errors: [], redirectUri: 'https://claude.ai/api/mcp/auth_callback?error=access_denied&state=xyz', error: null},
        })
        render(<OAuthAuthorization input={input}/>)
        await act(async () => fireEvent.click(screen.getByRole('button', {name: 'Deny Claude'})))
        expect(mockCallGraphQL.mock.calls[0][0].query).toContain('denyMCPOAuthAuthorization')
        expect(mockSendBrowserTo).toHaveBeenCalledWith('https://claude.ai/api/mcp/auth_callback?error=access_denied&state=xyz')
    })

    it('shows the errors of the approval and stays on the card', async () => {
        checked({request: request(), error: null})
        mockCallGraphQL.mockResolvedValue({
            approveMCPOAuthAuthorization: {errors: [{message: 'Something went wrong'}], redirectUri: null, error: null},
        })
        render(<OAuthAuthorization input={input}/>)
        await act(async () => fireEvent.click(screen.getByRole('button', {name: 'Approve Claude'})))
        expect(screen.getByTestId('oauth-errors')).toHaveTextContent('Something went wrong')
        expect(screen.getByRole('button', {name: 'Approve Claude'})).toBeEnabled()
        expect(mockSendBrowserTo).not.toHaveBeenCalled()
    })

    it('approves a client already authorized at once, and only once', async () => {
        checked({request: request({alreadyGranted: true}), error: null})
        mockCallGraphQL.mockResolvedValue({
            approveMCPOAuthAuthorization: {errors: [], redirectUri: 'https://claude.ai/api/mcp/auth_callback?code=ytac_2', error: null},
        })
        const {rerender} = render(<OAuthAuthorization input={input}/>)
        rerender(<OAuthAuthorization input={input}/>)
        await waitFor(() => expect(mockSendBrowserTo).toHaveBeenCalledWith('https://claude.ai/api/mcp/auth_callback?code=ytac_2'))
        expect(mockCallGraphQL).toHaveBeenCalledTimes(1)
        expect(screen.queryByTestId('oauth-consent')).not.toBeInTheDocument()
    })

    it('sends back an error the client may receive', () => {
        checked({
            request: null,
            error: {code: 'invalid_request', description: 'PKCE is required', redirectUri: 'https://claude.ai/api/mcp/auth_callback?error=invalid_request'},
        })
        render(<OAuthAuthorization input={input}/>)
        expect(mockSendBrowserTo).toHaveBeenCalledWith('https://claude.ai/api/mcp/auth_callback?error=invalid_request')
        expect(screen.queryByTestId('oauth-error')).not.toBeInTheDocument()
    })

    it('shows an error which must not reach the client, and redirects nowhere', () => {
        checked({
            request: null,
            error: {code: 'invalid_client', description: 'Unknown client', redirectUri: null},
        })
        render(<OAuthAuthorization input={input}/>)
        expect(screen.getByRole('heading', {level: 1})).toHaveTextContent('The MCP client cannot be authorized')
        expect(screen.getByTestId('oauth-error-code')).toHaveTextContent('invalid_client')
        expect(screen.getByTestId('oauth-error-description')).toHaveTextContent('Unknown client')
        expect(mockSendBrowserTo).not.toHaveBeenCalled()
    })

    it('never sends the browser to a script', () => {
        checked({
            request: null,
            error: {code: 'invalid_request', description: 'Bad', redirectUri: 'javascript:alert(1)'},
        })
        render(<OAuthAuthorization input={input}/>)
        expect(mockSendBrowserTo).not.toHaveBeenCalled()
        expect(screen.getByTestId('oauth-error-code')).toHaveTextContent('invalid_request')
    })
})
