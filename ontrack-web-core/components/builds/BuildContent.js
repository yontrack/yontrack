import {useContext} from "react";
import {UserContext} from "@components/providers/UserProvider";
import BuildContentPromotions from "@components/builds/BuildContentPromotions";
import BuildContentBuildLinks from "@components/builds/BuildContentBuildLinks";
import BuildContentValidations from "@components/builds/BuildContentValidations";
import BuildContentFindings from "@components/builds/BuildContentFindings";
import BuildContentEnvironments from "@components/builds/BuildContentEnvironments";
import BuildContentActivity from "@components/builds/BuildContentActivity";
import BuildSidePanel from "@components/builds/page/BuildSidePanel";
import {hasFindingsSection} from "@components/extension/findings/build/buildFindingsModel";

/**
 * Content of the build page below its header (#2307): a main column of sections, and a side panel
 * with the navigation and the metadata of the build.
 *
 * The order of the main column is fixed: *Promotions* first - every promotion level of the branch,
 * always visible - then the environments when the user may see them, the build links, the
 * validations, the findings when they apply, and the activity of the build.
 *
 * Which sections are shown is computed from the build, which is already loaded, and from the
 * user: no section appears or disappears once the page is rendered.
 */
export default function BuildContent({build}) {

    const user = useContext(UserContext)

    // The findings of the build (#2299), when the user may see them and the build was scanned
    const showFindings = hasFindingsSection(build)

    const showEnvironments = !!user.authorizations.environment?.view

    return (
        <div className="ot-build-page" data-testid="build-page">
            <div className="ot-build-page-main">
                <BuildContentPromotions build={build}/>
                {
                    showEnvironments &&
                    <BuildContentEnvironments build={build}/>
                }
                <BuildContentBuildLinks build={build}/>
                <BuildContentValidations build={build}/>
                {
                    showFindings &&
                    <BuildContentFindings key={`findings-${build.id}`} build={build}/>
                }
                <BuildContentActivity build={build}/>
            </div>
            <aside className="ot-build-page-side" aria-label="Build navigation and details">
                <BuildSidePanel build={build}/>
            </aside>
        </div>
    )
}
