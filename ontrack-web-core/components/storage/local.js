/**
 * Utilities to access the local storage
 */
import {useEffect, useState} from "react";

const selectedBuildFilter = (branchId) => `selected_build_filter_${branchId}`
const selectedBoundaryFilter = (projectId) => `selected_boundary_filter_${projectId}`
const selectedValidationStampFilter = (branchId) => `selected_validation_stamp_filter_${branchId}`
const dependencyLinksMode = 'dependency_links_mode'

export function getLocallySelectedDependencyLinksMode() {
    const json = localStorage.getItem(dependencyLinksMode)
    if (json) {
        return JSON.parse(json)?.mode
    } else {
        return undefined
    }
}

export function setLocallySelectedDependencyLinksMode(mode) {
    if (mode) {
        localStorage.setItem(
            dependencyLinksMode,
            JSON.stringify({mode})
        )
    } else {
        localStorage.removeItem(dependencyLinksMode)
    }
}

export function getLocallySelectedBuildFilter(branchId) {
    const json = localStorage.getItem(selectedBuildFilter((branchId)))
    if (json) {
        return JSON.parse(json)
    } else {
        return undefined
    }
}

export function setLocallySelectedBuildFilter(branchId, buildFilterResource) {
    if (buildFilterResource) {
        localStorage.setItem(
            selectedBuildFilter((branchId)),
            JSON.stringify(buildFilterResource)
        )
    } else {
        localStorage.removeItem(
            selectedBuildFilter((branchId))
        )
    }
}

export function getLocallySelectedBoundaryFilter(projectId) {
    const json = localStorage.getItem(selectedBoundaryFilter(projectId))
    if (json) {
        return JSON.parse(json)
    } else {
        return undefined
    }
}

export function setLocallySelectedBoundaryFilter(projectId, boundaryFilter) {
    if (boundaryFilter) {
        localStorage.setItem(
            selectedBoundaryFilter(projectId),
            JSON.stringify(boundaryFilter)
        )
    } else {
        localStorage.removeItem(
            selectedBoundaryFilter(projectId)
        )
    }
}

export function getLocallySelectedValidationFilter(branchId) {
    const json = localStorage.getItem(selectedValidationStampFilter((branchId)))
    if (json) {
        return JSON.parse(json)
    } else {
        return undefined
    }
}

export function setLocallySelectedValidationStampFilter(branchId, validationStampFilter) {
    if (validationStampFilter) {
        localStorage.setItem(
            selectedValidationStampFilter((branchId)),
            JSON.stringify(validationStampFilter)
        )
    } else {
        localStorage.removeItem(
            selectedValidationStampFilter((branchId))
        )
    }
}

const avAuditColumnVisibility = 'av_audit_column_visibility'

export function getAutoVersioningAuditColumnVisibility() {
    const json = localStorage.getItem(avAuditColumnVisibility)
    return json ? JSON.parse(json) : null
}

export function setAutoVersioningAuditColumnVisibility(visible) {
    localStorage.setItem(avAuditColumnVisibility, JSON.stringify(visible))
}

export const useLocalWorkflowShowDetails = () => {
    const localStorageKey = 'workflow-show-details'
    const initialValue = localStorage.getItem(localStorageKey);
    const [stateShowDetails, setStateShowDetails] = useState(initialValue === null || initialValue === 'yes')

    useEffect(() => {
        localStorage.setItem(localStorageKey, stateShowDetails ? 'yes' : 'no')
    }, [stateShowDetails])

    return {
        showDetails: stateShowDetails,
        toggleShowDetails: () => {
            setStateShowDetails(value => !value)
        },
    }
}

/**
 * Gets the chart options (interval & period) stored for a set of charts.
 *
 * The id of the set of charts, like "validation-charts", is used as the key.
 *
 * @returns {{interval, period}} or undefined if not set or not readable
 */
export function getLocalChartOptions(id) {
    const json = localStorage.getItem(id)
    if (json) {
        try {
            return JSON.parse(json)
        } catch (ignored) {
            // Corrupted entry: the defaults must be used instead
            return undefined
        }
    } else {
        return undefined
    }
}

export function setLocalChartOptions(id, {interval, period}) {
    localStorage.setItem(
        id,
        JSON.stringify({interval, period})
    )
}

const closeableAlert = (id) => `closeable-alert-${id}`

/**
 * Gets the closed state of a closeable alert.
 *
 * The id of the alert is used to build the key.
 *
 * @returns true if the alert has been closed by the user
 */
export function getLocalCloseableAlertClosed(id) {
    return localStorage.getItem(closeableAlert(id)) === 'yes'
}

export function setLocalCloseableAlertClosed(id, closed) {
    if (closed) {
        localStorage.setItem(closeableAlert(id), 'yes')
    } else {
        localStorage.removeItem(closeableAlert(id))
    }
}

const changeLogIssuesExport = 'change-log-issues-export'

/**
 * Gets the export preferences (format & grouping) used for the change log issues.
 *
 * @returns the preferences, or undefined if not set or not readable
 */
export function getLocalChangeLogIssuesExport() {
    const json = localStorage.getItem(changeLogIssuesExport)
    if (json) {
        try {
            return JSON.parse(json)
        } catch (ignored) {
            // Corrupted entry: the defaults must be used instead
            return undefined
        }
    } else {
        return undefined
    }
}

export function setLocalChangeLogIssuesExport(preferences) {
    localStorage.setItem(changeLogIssuesExport, JSON.stringify(preferences))
}

/**
 * Gets the grid layout stored for a page.
 *
 * The id of the layout, like "page-promotion-level-layout", is used as the key.
 *
 * @returns the layout, or undefined if not set or not readable
 */
export function getLocalGridLayout(id) {
    const json = localStorage.getItem(id)
    if (json) {
        try {
            return JSON.parse(json)
        } catch (ignored) {
            // Corrupted entry: the default layout must be used instead
            return undefined
        }
    } else {
        return undefined
    }
}

export function setLocalGridLayout(id, layout) {
    localStorage.setItem(id, JSON.stringify(layout))
}

const deliveryMapVisibility = 'delivery-map-visibility'

/**
 * What the reader has turned OFF on the delivery map, keyed by the id of each visibility entry.
 *
 * What is turned off rather than what is on, so that a kind added to the map later is drawn for
 * everyone rather than hidden from every reader who happens to have a preference stored. Everything
 * is shown by default: a map opening on a chain of promotions with no visible cause hides the very
 * thing which explains them.
 *
 * A per-screen convenience rather than a server preference: it says how one reader is looking at one
 * graph right now, and the server preference is already carrying the branch content view key, which
 * is a choice worth following the user from one browser to the next.
 *
 * @returns the preferences, or an empty object when there are none or they cannot be read
 */
export function getLocalDeliveryMapVisibility() {
    const json = localStorage.getItem(deliveryMapVisibility)
    if (json) {
        try {
            const parsed = JSON.parse(json)
            // A corrupted entry must not leave the reader looking at a map missing half its
            // vocabulary, and neither must one holding something which is not an object
            return parsed && typeof parsed === 'object' ? parsed : {}
        } catch (ignored) {
            return {}
        }
    } else {
        return {}
    }
}

export function setLocalDeliveryMapVisibility(visibility) {
    localStorage.setItem(deliveryMapVisibility, JSON.stringify(visibility))
}

const environmentMatrixFilter = 'environment-matrix-filter'

/**
 * The toolbar state of the Environments matrix, as this browser last left it.
 *
 * A per-browser convenience and not a server preference: it says how one reader was looking at the
 * matrix a moment ago, and the URL is what carries a choice worth sharing or bookmarking. When the
 * two disagree the URL wins - see `filterFromQuery`.
 *
 * @returns the stored filter, or null when there is none or it cannot be read
 */
export function getLocalEnvironmentMatrixFilter() {
    const json = localStorage.getItem(environmentMatrixFilter)
    if (json) {
        try {
            const parsed = JSON.parse(json)
            // A corrupted entry must not leave the matrix unable to render at all
            return parsed && typeof parsed === 'object' ? parsed : null
        } catch (ignored) {
            return null
        }
    } else {
        return null
    }
}

export function setLocalEnvironmentMatrixFilter(filter) {
    localStorage.setItem(environmentMatrixFilter, JSON.stringify(filter))
}

const recentlyVisited = 'recently-visited'

/**
 * The entities this browser visited last, the most recent first, as the command palette lists them
 * before anything is typed (#1884).
 *
 * Per browser rather than a server preference: it is a trail of where one reader has just been, not
 * a choice worth following them from one device to the next.
 *
 * Each entry is `{type, id, name, context, href}` - `type` being the id of a search result type, so
 * that the palette draws it with that type's icon. An entry without a link cannot be opened, and is
 * left out.
 *
 * @returns the entries, or an empty list when there are none or they cannot be read
 */
export function getLocalRecentlyVisited() {
    const json = localStorage.getItem(recentlyVisited)
    if (json) {
        try {
            const parsed = JSON.parse(json)
            return Array.isArray(parsed) ?
                parsed.filter(entry => entry && typeof entry === 'object' && entry.type && entry.href) :
                []
        } catch (ignored) {
            return []
        }
    } else {
        return []
    }
}

export function setLocalRecentlyVisited(entries) {
    localStorage.setItem(recentlyVisited, JSON.stringify(entries))
}

const highestPromotionsFormat = (uuid) => `highest-promotions-format-${uuid}`
const highestPromotionsFormats = ['TABLE', 'LADDER']

/**
 * The format a viewer switched a "Highest promotions per branch" widget to, keyed by the widget's
 * uuid (#2006).
 *
 * Per browser and never written to the dashboard: switching the format is how one viewer is looking
 * at the widget right now, needs no right to edit the dashboard, and must not change what anybody
 * else sees. With nothing stored, the configured format applies.
 *
 * @returns `TABLE` or `LADDER`, or undefined when nothing usable is stored
 */
export function getLocalHighestPromotionsFormat(uuid) {
    const value = localStorage.getItem(highestPromotionsFormat(uuid))
    return highestPromotionsFormats.includes(value) ? value : undefined
}

export function setLocalHighestPromotionsFormat(uuid, format) {
    localStorage.setItem(highestPromotionsFormat(uuid), format)
}

const buildValidationsView = 'build-validations-view'
const buildValidationsViews = ['GROUPED', 'STAMP', 'TABLE']

/**
 * The view this browser last chose for the Validations section of the build page (#2307):
 * `GROUPED` (by status), `STAMP` (#2312) or `TABLE`.
 *
 * Per browser rather than a server preference: it is how one reader likes to look at the runs of a
 * build, not a choice worth following them from one device to the next.
 *
 * @returns `GROUPED`, `STAMP` or `TABLE`, or undefined when nothing usable is stored
 */
export function getLocalBuildValidationsView() {
    const value = localStorage.getItem(buildValidationsView)
    return buildValidationsViews.includes(value) ? value : undefined
}

export function setLocalBuildValidationsView(view) {
    localStorage.setItem(buildValidationsView, view)
}
