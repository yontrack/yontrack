import BuildContentLinks from "@components/builds/BuildContentLinks";

/**
 * The *Consumers* of a build (#2131): the builds using this one.
 */
export default function BuildContentLinksUsedBy({build, onCount}) {
    return (
        <BuildContentLinks
            build={build}
            id="links-usedby"
            title="Consumers"
            description="builds using this one"
            fieldName="usedByQualified"
            emptyText="No consumer yet."
            onCount={onCount}
        />
    )
}
