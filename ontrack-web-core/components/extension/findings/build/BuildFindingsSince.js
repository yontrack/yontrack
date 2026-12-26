import Link from "next/link";
import {buildUri} from "@components/common/Links";
import {findingsBuildName} from "@components/extension/findings/build/buildFindingsModel";

/**
 * What the new findings of a build are new against (#2299): the previous build, when every scanned
 * stamp compared with the same one, else the previous scans of its stamps - on different builds -,
 * else nothing, the branch having no earlier scan at all.
 *
 * @param summary `Build.findingsSummary`
 */
export default function BuildFindingsSince({summary}) {
    if (summary.previousBuild) {
        return <>since <Link href={buildUri(summary.previousBuild)}>{findingsBuildName(summary.previousBuild)}</Link></>
    } else if (summary.hasPreviousScans) {
        return <>since the previous scans</>
    } else {
        return <>- no earlier scan on the branch</>
    }
}
