"use client";

import {useEffect} from "react";
import {signIn} from "next-auth/react";

/**
 * Signs the user in, back to the very URL of the page - its query string is the authorization
 * request of the MCP client, which must survive the trip to the identity provider.
 */
export default function SignInRedirect() {
    useEffect(() => {
        signIn(undefined, {callbackUrl: window.location.href})
    }, [])
    return (
        <main className="oauth-page">
            <div className="oauth-card" role="status" aria-live="polite">
                <p>Signing you in…</p>
            </div>
        </main>
    )
}
