import {getServerSession} from "next-auth";
import {authOptions} from "@/app/api/auth/authOptions";
import {authorizationInput} from "@components/extension/mcp/oauth/mcpOAuthModel";
import SignInRedirect from "./SignInRedirect";
import OAuthAuthorization from "./OAuthAuthorization";

export const metadata = {
    title: "Yontrack - Authorize an MCP client",
}

/**
 * Authorization endpoint of the OAuth authorization server of the MCP clients (#2314).
 *
 * The browser of the user lands here from an MCP client - Claude, Claude Code, Cursor... - with
 * an OAuth 2.1 authorization request in the query string. Yontrack's metadata names this page as
 * its `authorization_endpoint`; the backend does everything else.
 *
 * - Not signed in: through the identity provider, back here with the same query string.
 * - Signed in: the backend validates the request, with the user's own session, through the
 *   `/api/protected/graphql` route like every page - then the consent card, or straight back to
 *   the client.
 */
export default async function OAuthAuthorizePage({searchParams}) {
    const session = await getServerSession(authOptions)
    if (!session?.accessToken) {
        return <SignInRedirect/>
    }
    const input = authorizationInput(await searchParams)
    return <OAuthAuthorization input={input}/>
}
