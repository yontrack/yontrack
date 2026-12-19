import ProjectLink from "@components/projects/ProjectLink";
import BranchLink from "@components/branches/BranchLink";
import BuildLink from "@components/builds/BuildLink";
import PromotionLevelLink from "@components/promotionLevels/PromotionLevelLink";
import ValidationStampLink from "@components/validationStamps/ValidationStampLink";
import {displayText} from "@components/dashboards/view/bindings";

/**
 * The link of each kind of entity: the ones of the rest of the UI. They need the `id` of the
 * entity for the link itself, and read its `name` - and what the kind adds to it - for the text.
 */
const links = {
    PROJECT: (entity, text) => <ProjectLink project={entity} text={text}/>,
    BRANCH: (entity, text) => <BranchLink branch={entity} text={text}/>,
    BUILD: (entity, text) => <BuildLink build={entity} text={text}/>,
    PROMOTION_LEVEL: (entity, text) => <PromotionLevelLink promotionLevel={entity} text={text}/>,
    VALIDATION_STAMP: (entity, text) => <ValidationStampLink validationStamp={entity} text={text}/>,
}

/**
 * `EntityLink` block: a link to the page of a project, a branch, a build, a promotion level or a
 * validation stamp read in the result of the query.
 */
export default function EntityLinkBlock({options}) {
    const {kind, entity, text} = options
    const link = Object.prototype.hasOwnProperty.call(links, kind) ? links[kind] : undefined
    // Nothing to link to: the entity is not in the result, or was queried without its id
    if (!link || entity === null || typeof entity !== 'object' || entity.id === undefined || entity.id === null) {
        return null
    }
    return link(entity, displayText(text) || undefined)
}
