import {useState} from "react";
import Link from "next/link";
import {FaProjectDiagram} from "react-icons/fa";
import BuildSection from "@components/builds/page/BuildSection";
import BuildContentLinksUsing from "@components/builds/BuildContentLinksUsing";
import BuildContentLinksUsedBy from "@components/builds/BuildContentLinksUsedBy";
import {buildLinksUri} from "@components/common/Links";

const countText = (count) => (count === undefined || count === null) ? '…' : count

/**
 * The *Build links* section of the build page (#2307): its *Dependencies* and its *Consumers*
 * (#2131), side by side - stacked when narrow - each with its own project filter and pagination,
 * and a link to the graph of the build links.
 *
 * The count of the head gives both totals, dependencies first, as each block reports it.
 */
export default function BuildContentBuildLinks({build}) {

    const [usingCount, setUsingCount] = useState(null)
    const [usedByCount, setUsedByCount] = useState(null)

    return (
        <BuildSection
            id="build-links"
            title="Build links"
            count={`${countText(usingCount)} · ${countText(usedByCount)}`}
            extra={
                <Link
                    href={buildLinksUri(build)}
                    className="ot-build-links-graph"
                    data-testid="build-links-graph"
                >
                    <FaProjectDiagram aria-hidden="true"/> Links graph
                </Link>
            }
        >
            <div className="ot-build-links">
                <BuildContentLinksUsing build={build} onCount={setUsingCount}/>
                <BuildContentLinksUsedBy build={build} onCount={setUsedByCount}/>
            </div>
        </BuildSection>
    )
}
