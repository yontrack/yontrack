/**
 * Root layout for the auth page
 */

import "./auth.css"
import {themeInitScript} from "@components/theme/themeInitScript"

/**
 * Rendered per request, so that its scripts carry the nonce `proxy.js` puts in the
 * Content-Security-Policy (#2297). A prerendered page would carry none, and the browser would
 * refuse its inline scripts.
 */
export const dynamic = 'force-dynamic'

/** The title of the sign-in page - the other pages of this root, like `/oauth/authorize`, set their own. */
export const metadata = {
    title: "Yontrack - Signin",
}

export default function RootLayout({children}) {
    return (
        <>
            {/*
              `suppressHydrationWarning` because this is an App Router root
              layout, so React hydrates <html> itself - and by then the inline
              script below has already stamped `data-theme` and `color-scheme`
              on it, which the client render does not reproduce. Without this,
              every sign-in load logs an "extra attributes from the server"
              warning. It suppresses the warning for this element's attributes
              only, not for the tree below.
            */}
            <html lang="en" suppressHydrationWarning>
            <head>
                {/*
                  This route is a separate App Router root - it is not covered by
                  the provider stack in `pages/_app.js`. There is no user
                  preference to read before signing in, so the theme comes from
                  the same cookie mirror and OS preference the main application
                  starts from, resolved by the same script before the first paint.
                */}
                <script dangerouslySetInnerHTML={{__html: themeInitScript}}/>
            </head>
            <body>
            {children}
            </body>
            </html>
        </>
    )
}
