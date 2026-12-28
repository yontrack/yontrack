import BuildContentLinks from "@components/builds/BuildContentLinks";

/**
 * The *Dependencies* of a build (#2131): the builds this one uses.
 */
export default function BuildContentLinksUsing({build, onCount}) {
    return (
        <BuildContentLinks
            build={build}
            id="links-using"
            title="Dependencies"
            description="builds this one uses"
            fieldName="usingQualified"
            emptyText="No dependency."
            onCount={onCount}
        />
    )
}
