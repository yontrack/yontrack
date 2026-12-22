/**
 * A full navigation of the browser to `href`: a document load, not a Next.js route change.
 *
 * Its own module so that a test can mock it: jsdom implements no navigation, and since jsdom 21
 * neither `window.location` nor its `assign` can be replaced or spied on (#2289).
 *
 * @param {string} href Where to go
 */
export function assignLocation(href) {
    window.location.assign(href)
}
