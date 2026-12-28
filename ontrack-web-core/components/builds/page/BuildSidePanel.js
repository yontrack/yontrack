import BuildNavigation from "@components/builds/page/side/BuildNavigation";
import BuildMetadata from "@components/builds/page/side/BuildMetadata";

/**
 * Side panel of the build page (#2307): the navigation around the build, then its metadata.
 */
export default function BuildSidePanel({build}) {
    if (!build?.id) {
        return null
    }
    return (
        <>
            <BuildNavigation build={build}/>
            <BuildMetadata build={build}/>
        </>
    )
}
