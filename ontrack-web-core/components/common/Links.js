import {findingsFilterToQuery, findingsSortToQuery} from "@components/extension/findings/findingsModel";
import {buildFindingsFilterToQuery} from "@components/extension/findings/build/buildFindingsModel";
import {readingTileId} from "@components/extension/scorecard/scorecardModel";

export function homeUri() {
    return `/`
}

export function projectUri(project) {
    return `/project/${project.id}`
}

export function projectPermissionsUri(project) {
    return `/project/${project.id}/permissions`
}

export function projectBuildSearchUri(project) {
    return `/project/search/${project.id}`
}
export function branchUri(branch) {
    return `/branch/${branch.id}`
}

export function branchLinksUri(branch) {
    return `/branch/${branch.id}/links`
}

export function branchPromotionLevelsUri(branch) {
    return `/branch/${branch.id}/promotionLevels`
}

export function branchValidationStampsUri(branch) {
    return `/branch/${branch.id}/validationStamps`
}

export function branchAutoVersioningUri(branch) {
    return `/extension/auto-versioning/config/${branch.id}`
}

export function buildUri(build) {
    return `/build/${build.id}`
}

export function buildLinksUri(build) {
    return `/build/${build.id}/links`
}

export function buildAuditTrailUri(build) {
    return `/build/${build.id}/audit-trail`
}

/**
 * Download of the JSON export of the trail of a build, through the protected downloads of the UI,
 * which carry the token of the session.
 */
export function buildAuditTrailExportUri(build) {
    return `/api/protected/downloads/audit-trail/builds/${build.id}/export`
}

/**
 * Download of the evidence archive of a build — a ZIP of its active evidence, its manifest and its
 * trail — through the protected downloads of the UI, which carry the token of the session.
 */
export function buildEvidenceArchiveUri(build) {
    return `/api/protected/downloads/audit-trail/builds/${build.id}/evidence-archive`
}

/**
 * Content of an evidence, through the protected downloads of the UI, which carry the token of the
 * session and keep the headers the backend serves it with.
 */
export function evidenceDownloadUri(evidence) {
    return `/api/protected/downloads/audit-trail/evidence/${evidence.id}`
}

/**
 * Download of the export of the events, through the protected downloads of the UI, which carry
 * the token of the session.
 *
 * @param format `csv` or `json`
 * @param variables Variables of the filter, as given by `eventsFilterVariables` - from, to, user,
 * eventTypes, project, actor
 */
export function eventsExportUri(format, variables = {}) {
    const params = new URLSearchParams({format})
    Object.entries(variables).forEach(([name, value]) => {
        if (Array.isArray(value)) {
            value.forEach(item => params.append(name, item))
        } else if (value !== undefined && value !== null) {
            params.append(name, value)
        }
    })
    return `/api/protected/downloads/events/export?${params.toString()}`
}

/**
 * Upload of an evidence to a validation run, through the protected uploads of the UI.
 */
export function validationRunEvidenceUploadUri(run) {
    return `/api/protected/uploads/audit-trail/validation-runs/${run.id}/evidence`
}

export function scmChangeLogUri(from, to) {
    return `/extension/scm/changelog?from=${from}&to=${to}`
}

export function autoVersioningAuditEntryUri(uuid) {
    return `/extension/auto-versioning/audit/detail/${uuid}`
}

export function promotionLevelUri(promotionLevel) {
    return `/promotionLevel/${promotionLevel.id}`
}

export function promotionRunUri(promotionRun) {
    return `/promotionRun/${promotionRun.id}`
}

export function validationStampUri(validationStamp) {
    return `/validationStamp/${validationStamp.id}`
}

export function validationRunUri(validationRun) {
    return `/validationRun/${validationRun.id}`
}

/**
 * Page listing the projects carrying a label. The page itself is added by #1805;
 * the label chips and the admin page's project count already point at it.
 */
export function projectLabelUri(label) {
    return `/project-labels/${label.id}`
}

/**
 * Page of a security finding. The page itself is added by #1865; the search results of the
 * findings (#1862) already point at it.
 */
export function findingUri(finding) {
    return `/extension/findings/finding/${finding.id}`
}

/**
 * Page following a finding across all the projects, by its external ID.
 */
export function findingFanOutUri(externalId) {
    return `/extension/findings/fan-out?finding=${encodeURIComponent(externalId)}`
}

/**
 * Findings page of a project, optionally filtered. The filter goes in the query of the URL, with
 * the criteria of `Project.findings(filter)`: severity, state, branch, scanner and kind.
 */
export function projectFindingsUri(project, filter = {}) {
    const query = new URLSearchParams(findingsFilterToQuery(filter)).toString()
    return `/extension/findings/project/${project.id}${query ? `?${query}` : ''}`
}

/**
 * Findings page of a build (#2299), optionally filtered. The filter goes in the query of the URL,
 * with the criteria of `Build.findings(filter)`: severity, kind, scanner, validationStamp and
 * newOnly.
 */
export function buildFindingsUri(build, filter = {}) {
    const query = new URLSearchParams(buildFindingsFilterToQuery(filter)).toString()
    return `/extension/findings/build/${build.id}${query ? `?${query}` : ''}`
}

/**
 * Download of the export of the findings of a project (#2300), filtered and sorted as its findings
 * page, through the protected downloads of the UI, which carry the token of the session.
 *
 * @param project Project, with its `id`
 * @param format `sarif`, `html` or `csv`
 * @param filter Filter of the page, as for `projectFindingsUri`
 * @param sort Order of the page, as for `findingsSortToQuery`
 */
export function projectFindingsExportUri(project, format, filter = {}, sort) {
    const query = new URLSearchParams({format, ...findingsFilterToQuery(filter), ...findingsSortToQuery(sort)})
    return `/api/protected/downloads/findings/project/${project.id}/export?${query.toString()}`
}

/**
 * Download of the export of the findings of a build (#2300), filtered as its findings page, through
 * the protected downloads of the UI, which carry the token of the session.
 *
 * @param build Build, with its `id`
 * @param format `sarif`, `html` or `csv`
 * @param filter Filter of the page, as for `buildFindingsUri`
 */
export function buildFindingsExportUri(build, format, filter = {}) {
    const query = new URLSearchParams({format, ...buildFindingsFilterToQuery(filter)})
    return `/api/protected/downloads/findings/builds/${build.id}/export?${query.toString()}`
}

/**
 * Scorecard page of a project: each of its readings with its trend and what explains it.
 *
 * @param project Project, with its `id`
 * @param set Set to open, `project` or the name of an estate - the default set when not given
 */
export function projectScorecardUri(project, set) {
    return `/extension/scorecard/project/${project.id}${set ? `?set=${encodeURIComponent(set)}` : ''}`
}

/**
 * One reading on the scorecard page of a project, which scrolls to its tile.
 *
 * @param project Project, with its `id`
 * @param set Set of the reading, `project` or the name of an estate
 * @param key Key of the reading, like `security.remediationTime`
 */
export function projectScorecardReadingUri(project, set, key) {
    return `${projectScorecardUri(project, set)}#${readingTileId(set, key)}`
}

/**
 * The scorecards of the estates: the list of the estates, each linking to its scorecard.
 */
export function scorecardsUri() {
    return '/extension/scorecard/scorecards'
}

/**
 * Scorecard of an estate: its projects × its readings.
 *
 * @param estate Estate, with its `name`
 */
export function estateScorecardUri(estate) {
    return `/extension/scorecard/estate/${encodeURIComponent(estate.name)}`
}

export function restPromotionLevelImageUri(promotionLevel) {
    return `/api/protected/images/promotionLevels/${promotionLevel.id}`
}

export function restPredefinedPromotionLevelImageUri(predefinedPromotionLevel) {
    return `/api/protected/images/predefinedPromotionLevels/${predefinedPromotionLevel.id}`
}

export function restPredefinedValidationStampImageUri(predefinedValidationStamp) {
    return `/api/protected/images/predefinedValidationStamps/${predefinedValidationStamp.id}`
}

export function restValidationStampImageUri(validationStamp) {
    return `/api/protected/images/validationStamps/${validationStamp.id}`
}

/**
 * Administration of every agent of the instance.
 */
export function agentsUri() {
    return `/core/admin/agents`
}

/**
 * The widget library: the widget definitions of the current user and the shared ones.
 */
export function widgetLibraryUri() {
    return `/core/dashboards/widget-library`
}

/**
 * The widget designer: the page where a widget definition is written.
 *
 * @param id ID of a draft or of a published definition, whose draft is then opened. Nothing for a
 * new definition.
 * @param dashboard UUID of the dashboard to go back to once the definition is published, where it
 * is then placed. Nothing to go back to the widget library.
 */
export function widgetDesignerUri({id, dashboard} = {}) {
    const uri = id ? `/core/dashboards/widget-designer/${encodeURIComponent(id)}` : `/core/dashboards/widget-designer`
    return dashboard ? `${uri}?dashboard=${encodeURIComponent(dashboard)}` : uri
}

/**
 * The home page on a dashboard, in edition, with a published widget definition placed on it.
 */
export function dashboardWithNewWidgetDefinitionUri(dashboard, definitionId) {
    return `/?dashboard=${encodeURIComponent(dashboard)}&addWidgetDefinition=${encodeURIComponent(definitionId)}`
}

/**
 * The agents of the current user.
 */
export function myAgentsUri() {
    return `/core/admin/my-agents`
}

/**
 * Page of one agent: its details and its tokens.
 */
export function agentUri(agent) {
    return `/core/admin/agents/${agent.id}`
}
