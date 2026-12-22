package net.nemerosa.ontrack.kdsl.spec

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.kdsl.connector.graphql.convert
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.BuildLastBuildBeforeQuery
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.ShareBuildFilterMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.StandardBuildFilter
import net.nemerosa.ontrack.kdsl.connector.graphqlConnector

/**
 * Type of the standard build filters.
 */
const val STANDARD_BUILD_FILTER_TYPE = "net.nemerosa.ontrack.service.StandardBuildFilterProvider"

/**
 * Saves a standard build filter on this branch, shared with all users.
 *
 * @param name Name of the filter
 * @param data Criteria of the filter, as the fields of a standard build filter
 */
fun Branch.shareBuildFilter(name: String, data: Map<String, Any?>): Branch {
    graphqlConnector.mutate(
        ShareBuildFilterMutation(
            branchId = id.toInt(),
            name = name,
            type = STANDARD_BUILD_FILTER_TYPE,
            data = data.asJson(),
        )
    ) {
        it?.shareBuildFilter?.payloadUserErrors?.convert()
    }
    return this
}

/**
 * The last build before this one, on its branch, which matches a filter.
 *
 * @property build Name of the matching build, `null` when none
 * @property distance Number of builds from the matching build to this one
 * @property error Why the filter cannot apply
 */
data class BuildBefore(
    val build: String?,
    val distance: Int?,
    val error: String?,
)

/**
 * The last build before this one, on its branch, which matches [filter].
 */
fun Build.lastBuildBefore(filter: StandardBuildFilter): BuildBefore? =
    graphqlConnector.query(
        BuildLastBuildBeforeQuery(id = id.toInt(), filter = filter)
    )?.build?.lastBuildBefore?.let {
        BuildBefore(build = it.build?.name, distance = it.distance, error = it.error)
    }
