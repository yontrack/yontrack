import BuildSection from "@components/builds/page/BuildSection";
import BuildContentNotifications from "@components/builds/BuildContentNotifications";
import BuildContentAgents from "@components/builds/BuildContentAgents";
import {hasAgentsSection} from "@components/builds/agents/buildAgents";

/**
 * The *Activity* section of the build page (#2307): its notifications, and what agents had to do
 * with it when there is something to show (#2033). Separate blocks, each with its own query - not a
 * merged timeline.
 */
export default function BuildContentActivity({build}) {
    return (
        <BuildSection id="activity" title="Activity">
            <div className="ot-build-activity">
                <BuildContentNotifications build={build}/>
                {
                    hasAgentsSection(build) &&
                    <BuildContentAgents key={`agents-${build.id}`} build={build}/>
                }
            </div>
        </BuildSection>
    )
}
