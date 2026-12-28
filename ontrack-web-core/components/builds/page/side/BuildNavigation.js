import Link from "next/link";
import {FaBackwardStep, FaCodeCompare, FaForwardStep} from "react-icons/fa6";
import {FaProjectDiagram, FaShieldAlt} from "react-icons/fa";
import {buildKnownName} from "@components/common/Titles";
import {buildAuditTrailUri, buildLinksUri, buildUri, scmChangeLogUri} from "@components/common/Links";
import {isAuthorized} from "@components/common/authorizations";

/**
 * Navigation around a build, at the top of the side panel of the build page (#2307): its previous
 * and next builds on the branch, then the change log since the previous build (#2106), the graph of
 * its links and its audit trail.
 *
 * @param build Build with its `previousBuild`, `nextBuild`, `branch.scmBranchInfo.changeLogs` and
 *              `authorizations`
 */
export default function BuildNavigation({build}) {
    const {previousBuild, nextBuild} = build
    const changeLogs = build.branch?.scmBranchInfo?.changeLogs
    const auditTrail = isAuthorized(build, "auditTrail", "view")

    return (
        <nav className="ot-build-panel ot-build-side-nav" aria-label="Build navigation" data-testid="build-nav">
            {
                (previousBuild || nextBuild) &&
                <div className="ot-build-side-nav-builds">
                    {
                        previousBuild &&
                        <Link
                            href={buildUri(previousBuild)}
                            className="ot-build-side-nav-build"
                            aria-label={`Previous build: ${buildKnownName(previousBuild)}`}
                            title={`Previous build: ${buildKnownName(previousBuild)}`}
                            data-testid="build-nav-previous"
                        >
                            <FaBackwardStep aria-hidden="true"/>
                            <span className="ot-build-mono ot-build-side-nav-name">{buildKnownName(previousBuild)}</span>
                        </Link>
                    }
                    {
                        nextBuild &&
                        <Link
                            href={buildUri(nextBuild)}
                            className="ot-build-side-nav-build ot-build-side-nav-build-next"
                            aria-label={`Next build: ${buildKnownName(nextBuild)}`}
                            title={`Next build: ${buildKnownName(nextBuild)}`}
                            data-testid="build-nav-next"
                        >
                            <span className="ot-build-mono ot-build-side-nav-name">{buildKnownName(nextBuild)}</span>
                            <FaForwardStep aria-hidden="true"/>
                        </Link>
                    }
                </div>
            }
            <div className="ot-build-side-nav-links">
                {
                    changeLogs && previousBuild &&
                    <Link
                        href={scmChangeLogUri(previousBuild.id, build.id)}
                        title={`Change log since ${buildKnownName(previousBuild)}`}
                        data-testid="build-nav-change-log"
                    >
                        <FaCodeCompare aria-hidden="true"/> Change log
                    </Link>
                }
                <Link
                    href={buildLinksUri(build)}
                    title="Displays what this build depends on, and what uses it"
                    data-testid="build-nav-links"
                >
                    <FaProjectDiagram aria-hidden="true"/> Links graph
                </Link>
                {
                    auditTrail &&
                    <Link
                        href={buildAuditTrailUri(build)}
                        title="Displays the audit trail of the build: its entries and their verification"
                        data-testid="build-audit-trail-command"
                    >
                        <FaShieldAlt aria-hidden="true"/> Audit trail
                    </Link>
                }
            </div>
        </nav>
    )
}
