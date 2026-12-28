"use client";

import {useEffect, useRef, useState} from "react";
import {callGraphQL, useQuery} from "@components/services/GraphQL";
import {
    approveMCPOAuthAuthorizationMutation,
    denyMCPOAuthAuthorizationMutation,
    mcpOAuthAuthorizationCheckQuery,
} from "@components/extension/mcp/oauth/mcpOAuthGraphQL";
import {clientHost, navigableRedirect} from "@components/extension/mcp/oauth/mcpOAuthModel";
import {sendBrowserTo} from "@components/extension/mcp/oauth/oauthNavigation";

/** Where the user sets the write mode of the MCP server */
const PROFILE_URI = "/core/admin/userProfile"

/**
 * Sends the browser back to the MCP client, unless the URL would run a script.
 *
 * @returns {boolean} Whether the browser is on its way
 */
const goTo = (url) => {
    const target = navigableRedirect(url)
    if (target) {
        sendBrowserTo(target)
        return true
    }
    return false
}

/**
 * The consent page of an MCP client (#2314): validates the authorization request with the backend,
 * then either sends the browser back to the client - an error it may receive, a client already
 * authorized - or asks the user.
 *
 * @param input `MCPOAuthAuthorizationInput`, from the query string
 */
export default function OAuthAuthorization({input}) {

    const {data: check, error: checkError, loading, finished} = useQuery(mcpOAuthAuthorizationCheckQuery, {
        variables: {input},
        dataFn: data => data?.mcpOAuthAuthorizationCheck,
    })

    // Outcome of the approval or of the denial
    const [submitting, setSubmitting] = useState(false)
    const [redirecting, setRedirecting] = useState(false)
    const [outcome, setOutcome] = useState(null)

    const submit = async (mutation, node) => {
        setSubmitting(true)
        setOutcome(null)
        try {
            const data = await callGraphQL({query: mutation, variables: {input}})
            const payload = data?.[node]
            if (!payload) {
                // Signed out on the way (expired session): `callGraphQL` takes the browser away
                return
            }
            if (payload.errors?.length > 0) {
                setOutcome({errors: payload.errors.map(it => it.message)})
            } else if (payload.error) {
                if (goTo(payload.error.redirectUri)) {
                    setRedirecting(true)
                } else {
                    setOutcome({error: payload.error})
                }
            } else if (goTo(payload.redirectUri)) {
                setRedirecting(true)
            } else {
                setOutcome({errors: ["Yontrack did not say where to send you back to the client."]})
            }
        } catch (ex) {
            setOutcome({errors: [ex.message]})
        } finally {
            setSubmitting(false)
        }
    }

    const approve = () => submit(approveMCPOAuthAuthorizationMutation, 'approveMCPOAuthAuthorization')
    const deny = () => submit(denyMCPOAuthAuthorizationMutation, 'denyMCPOAuthAuthorization')

    // An error the client may receive, or a client already authorized: no card at all. Once only,
    // so that a second render - React's development double effects included - never mints a
    // second code.
    const handled = useRef(false)
    useEffect(() => {
        if (!check || handled.current) return
        if (check.error) {
            if (goTo(check.error.redirectUri)) {
                handled.current = true
                setRedirecting(true)
            }
        } else if (check.request?.alreadyGranted) {
            handled.current = true
            approve()
        }
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [check])

    const sendingBack = redirecting || (check?.error && navigableRedirect(check.error.redirectUri)) || (check?.request?.alreadyGranted && !outcome)

    let content
    if (loading || !finished) {
        content = <StatusCard text="Checking the request of the MCP client…"/>
    } else if (checkError) {
        content = <ErrorCard
            title="The request could not be checked"
            description={checkError}
        />
    } else if (sendingBack) {
        content = <StatusCard text="Sending you back to the MCP client…"/>
    } else if (outcome?.error) {
        content = <ErrorCard
            title="The MCP client cannot be authorized"
            code={outcome.error.code}
            description={outcome.error.description}
        />
    } else if (check?.error) {
        content = <ErrorCard
            title="The MCP client cannot be authorized"
            code={check.error.code}
            description={check.error.description}
        />
    } else if (check?.request) {
        content = <ConsentCard
            request={check.request}
            submitting={submitting}
            errors={outcome?.errors}
            onApprove={approve}
            onDeny={deny}
        />
    } else {
        content = <ErrorCard
            title="The request could not be checked"
            description="Yontrack returned neither a request nor an error."
        />
    }

    return <main className="oauth-page">{content}</main>
}

function StatusCard({text}) {
    return (
        <div className="oauth-card" role="status" aria-live="polite">
            <p>{text}</p>
        </div>
    )
}

function ErrorCard({title, code, description}) {
    return (
        <section className="oauth-card" aria-labelledby="oauth-error-title" data-testid="oauth-error">
            <h1 id="oauth-error-title">{title}</h1>
            <p role="alert" data-testid="oauth-error-description">{description}</p>
            {
                code &&
                <p className="oauth-secondary">
                    Error code: <code data-testid="oauth-error-code">{code}</code>
                </p>
            }
            <p className="oauth-secondary">
                You were not sent back to the client. You can close this page.
            </p>
        </section>
    )
}

function ConsentCard({request, submitting, errors, onApprove, onDeny}) {
    const {client} = request
    const host = clientHost(client.clientId)
    // `https:` only: the Content-Security-Policy refuses any other image source anyway
    const logo = client.logoUri?.startsWith('https://') ? client.logoUri : null
    return (
        <section className="oauth-card" aria-labelledby="oauth-consent-title" data-testid="oauth-consent">
            <header className="oauth-client">
                {
                    logo &&
                    // eslint-disable-next-line @next/next/no-img-element
                    <img src={logo} alt="" width={48} height={48} className="oauth-logo"/>
                }
                <h1 id="oauth-consent-title">
                    Authorize <span data-testid="oauth-client-name">{client.name}</span>
                </h1>
            </header>

            <p>
                <strong>{client.name}</strong> asks to use the Yontrack MCP server.
                {
                    client.clientUri &&
                    <> It describes itself at <a href={client.clientUri} target="_blank" rel="noopener noreferrer">
                        {client.clientUri}<span className="oauth-sr-only"> (opens in a new tab)</span>
                    </a>.</>
                }
                {
                    !client.clientUri && host &&
                    <> Its identity is published by <strong>{host}</strong>.</>
                }
            </p>

            <h2>You will be sent back to</h2>
            <p className="oauth-redirect-host" data-testid="oauth-redirect-host">{request.redirectHost}</p>
            <p className="oauth-secondary oauth-break" data-testid="oauth-redirect-uri">{request.redirectUri}</p>

            <h2>What it will be able to do</h2>
            <p>
                It will act <strong>as you, with your rights</strong>, within your{" "}
                <a href={PROFILE_URI} target="_blank" rel="noopener noreferrer">
                    MCP write mode<span className="oauth-sr-only"> (opens your profile in a new tab)</span>
                </a>.
                You can revoke it at any time from your profile, under <em>Authorized clients</em>.
            </p>

            {
                errors?.length > 0 &&
                <div role="alert" className="oauth-errors" data-testid="oauth-errors">
                    {errors.map((message, index) => <p key={index}>{message}</p>)}
                </div>
            }

            <div className="oauth-actions">
                <button
                    type="button"
                    className="oauth-button oauth-button-secondary"
                    onClick={onDeny}
                    disabled={submitting}
                    aria-label={`Deny ${client.name}`}
                >
                    Deny
                </button>
                <button
                    type="button"
                    className="oauth-button"
                    onClick={onApprove}
                    disabled={submitting}
                    aria-label={`Approve ${client.name}`}
                >
                    Approve
                </button>
            </div>
        </section>
    )
}
