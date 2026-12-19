import Link from "next/link";

/**
 * Where a link written in a view - or read in the result of a query - may lead: a page of Yontrack
 * (`/project/12`) or an `http(s)` address. Anything else, `javascript:` above all, is not a link.
 *
 * @returns `{href, external}`, or `null` when the text is not a link
 */
export function linkTarget(href) {
    if (typeof href !== 'string') return null
    if (/^\/(?![/\\])/.test(href)) return {href, external: false}
    if (/^https?:\/\//i.test(href)) return {href, external: true}
    return null
}

/**
 * A link around some content of a block, or the content alone when `href` is not a link.
 */
export default function ViewLink({href, children}) {
    const target = linkTarget(href)
    if (!target) return <>{children}</>
    if (target.external) {
        return <a href={target.href} target="_blank" rel="noopener noreferrer">{children}</a>
    }
    return <Link href={target.href}>{children}</Link>
}
