package net.nemerosa.ontrack.extension.findings.query

import net.nemerosa.ontrack.common.UserException
import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.extension.findings.model.FindingKind
import net.nemerosa.ontrack.extension.findings.model.FindingSeverity
import net.nemerosa.ontrack.extension.findings.model.FindingState

/**
 * Filter on the findings of a project. Every criterion is optional, and they all apply together.
 */
@APIDescription("Filter on the findings of a project. Every criterion is optional, and they all apply together.")
data class FindingFilter(
    @APIDescription("Maximum severity of the finding across its observations")
    val severity: FindingSeverity? = null,
    @APIDescription("State of the finding: in the project, or on the branch when one is given")
    val state: FindingState? = null,
    @APIDescription("Name of a branch the finding has been exposed on, resolved or not. The state then applies to this branch.")
    val branch: String? = null,
    @APIDescription("Name of the scanner which reported the finding")
    val scanner: String? = null,
    @APIDescription("Kind of scan which reported the finding")
    val kind: FindingKind? = null,
    @APIDescription("Exact component of a scan which observed the finding: the finding was observed at least once by a scan tagged with this component, on an enabled branch. The observations of a purged build no longer count. Cannot be used with `noComponent`.")
    val component: String? = null,
    @APIDescription("Only the findings never observed by a scan with a component, on an enabled branch. The observations of a purged build no longer count. Cannot be used with `component`.")
    val noComponent: Boolean? = null,
)

/**
 * The criterion of a filter on the component of the scans of the findings.
 */
sealed interface FindingComponentCriterion {

    /**
     * Matches the findings observed at least once by a scan tagged with this component
     */
    data class Component(val component: String) : FindingComponentCriterion

    /**
     * Matches the findings never observed by a tagged scan
     */
    data object NoComponent : FindingComponentCriterion

    /**
     * Whether the findings observed with some components match
     */
    fun matches(components: Collection<String>): Boolean = when (this) {
        is Component -> component in components
        NoComponent -> components.isEmpty()
    }

    companion object {
        /**
         * The criterion of the `component` and `noComponent` fields of a filter, `null` without any.
         * A blank component is no criterion.
         *
         * @throws FindingFilterComponentException When both are set
         */
        fun of(component: String?, noComponent: Boolean?): FindingComponentCriterion? {
            val value = component?.trim()?.takeIf { it.isNotEmpty() }
            return when {
                value != null && noComponent == true -> throw FindingFilterComponentException()
                value != null -> Component(value)
                noComponent == true -> NoComponent
                else -> null
            }
        }
    }
}

/**
 * A filter asking for both a component and no component.
 */
class FindingFilterComponentException : UserException(
    "A filter on the findings cannot have both `component` and `noComponent`."
)
