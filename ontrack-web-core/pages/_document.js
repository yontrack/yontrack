import {Head, Html, Main, NextScript} from 'next/document'
import {themeInitScript} from "@components/theme/themeInitScript"
import {nonceOf} from "@components/security/securityHeaders"

export default function Document({nonce}) {
    return (
        <Html lang="en">
            <Head nonce={nonce}>
                {/*
                  Decides the theme before the first paint. The server does not
                  know the user's choice, which lives in the browser; this runs
                  ahead of React and stamps `data-theme` on <html>, which is
                  what every colour in `globals.css` keys off.
                */}
                <script nonce={nonce} dangerouslySetInnerHTML={{__html: themeInitScript}}/>
            </Head>
            <body>
            <Main/>
            <NextScript nonce={nonce}/>
            </body>
        </Html>
    )
}

/**
 * The nonce of the response, from the Content-Security-Policy `proxy.js` puts on the request
 * (#2297). Next writes an inline bootstrap script per page under Turbopack, which the policy
 * allows by this nonce only - which is why the pages are rendered per request (see
 * `App.getInitialProps` in `_app.js`): a prerendered page would carry no nonce.
 */
Document.getInitialProps = async (ctx) => {
    const initialProps = await ctx.defaultGetInitialProps(ctx)
    return {...initialProps, nonce: nonceOf(ctx.req?.headers?.['content-security-policy'])}
}
