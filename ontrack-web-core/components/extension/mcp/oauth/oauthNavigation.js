/**
 * Sends the browser to a URL outside the UI - the redirect URI of an MCP client (#2314). Apart
 * from the page so that the page can be tested without leaving jsdom.
 *
 * `replace`, so that Back does not land on a consent page whose request has been used already.
 * A navigation, never a form post: `form-action` of the Content-Security-Policy would refuse an
 * arbitrary redirect URI, a navigation it does not govern.
 */
export function sendBrowserTo(url) {
    window.location.replace(url)
}
