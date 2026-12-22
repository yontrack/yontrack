package net.nemerosa.ontrack.extension.general.graphql

import graphql.schema.DataFetchingEnvironment
import graphql.schema.GraphQLFieldDefinition
import net.nemerosa.ontrack.extension.general.BranchValidationExpectations
import net.nemerosa.ontrack.extension.general.ValidationExpectationService
import net.nemerosa.ontrack.extension.general.ValidationExpectations.TRACKED_BUILDS
import net.nemerosa.ontrack.graphql.schema.GQLProjectEntityFieldContributor
import net.nemerosa.ontrack.graphql.support.listType
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.ProjectEntity
import net.nemerosa.ontrack.model.structure.ProjectEntityType
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * Contributes `validationExpectations` to builds (#2283): the validations the build is expected to get,
 * and which have not reported.
 */
@Component
class ValidationExpectationsGQLFieldContributor(
    private val validationExpectationService: ValidationExpectationService,
    private val gqlTypeValidationExpectation: GQLTypeValidationExpectation,
) : GQLProjectEntityFieldContributor {

    override fun getFields(
        projectEntityClass: Class<out ProjectEntity>,
        projectEntityType: ProjectEntityType,
    ): List<GraphQLFieldDefinition>? =
        if (projectEntityType == ProjectEntityType.BUILD) {
            listOf(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name("validationExpectations")
                    .description(
                        "Validations which this build is expected to get and which have not reported: in flight, " +
                                "or stuck beyond the limit learned from their history. Only the latest $TRACKED_BUILDS builds of " +
                                "a branch are tracked. Computed once per request for the whole branch."
                    )
                    .type(listType(gqlTypeValidationExpectation.typeRef))
                    .dataFetcher { env ->
                        val build: Build = env.getSource()!!
                        branchExpectations(env, build.branch, validationExpectationService).forBuild(build)
                    }
                    .build()
            )
        } else {
            null
        }

    companion object {
        /**
         * Key, in the context of a GraphQL request, of the expected validations per branch ID
         */
        private const val CONTEXT_EXPECTATIONS = "general.validationExpectations"

        /**
         * Expected validations of a branch, computed once per GraphQL request.
         */
        fun branchExpectations(
            env: DataFetchingEnvironment,
            branch: Branch,
            validationExpectationService: ValidationExpectationService,
        ): BranchValidationExpectations {
            val cache = env.graphQlContext.computeIfAbsent(CONTEXT_EXPECTATIONS) {
                ConcurrentHashMap<Int, BranchValidationExpectations>()
            }!!
            return cache.computeIfAbsent(branch.id()) {
                validationExpectationService.getBranchExpectations(branch)
            }
        }
    }
}
