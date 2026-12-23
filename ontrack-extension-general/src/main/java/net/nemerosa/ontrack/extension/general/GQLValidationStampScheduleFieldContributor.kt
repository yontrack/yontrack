package net.nemerosa.ontrack.extension.general

import graphql.Scalars.GraphQLInt
import graphql.Scalars.GraphQLString
import graphql.schema.GraphQLArgument
import graphql.schema.GraphQLFieldDefinition
import graphql.schema.GraphQLNonNull
import graphql.schema.GraphQLObjectType
import net.nemerosa.ontrack.graphql.schema.GQLProjectEntityFieldContributor
import net.nemerosa.ontrack.graphql.support.GQLScalarLocalDateTime
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.ProjectEntity
import net.nemerosa.ontrack.model.structure.ProjectEntityType
import net.nemerosa.ontrack.model.structure.PropertyService
import net.nemerosa.ontrack.model.structure.StructureService
import net.nemerosa.ontrack.model.structure.ValidationStamp
import org.springframework.stereotype.Component

/**
 * `ValidationStamp.validationSchedule`: the schedule of the runs of the validation stamp, if any (#2278).
 */
@Component
class GQLValidationStampScheduleFieldContributor(
    private val propertyService: PropertyService,
    private val structureService: StructureService,
) : GQLProjectEntityFieldContributor {

    companion object {
        private const val TYPE = "ValidationSchedule"
        private const val ARG_BUILD_ID = "buildId"
    }

    private val type: GraphQLObjectType by lazy {
        GraphQLObjectType.newObject()
            .name(TYPE)
            .description("Schedule of the runs of a validation stamp")
            .field(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name("cron")
                    .description("Cron expression, as entered")
                    .type(GraphQLNonNull(GraphQLString))
                    .dataFetcher { env -> env.getSource<ValidationScheduleData>()!!.schedule.cron }
                    .build()
            )
            .field(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name("timeZone")
                    .description("Time zone in which the cron is evaluated")
                    .type(GraphQLNonNull(GraphQLString))
                    .dataFetcher { env -> env.getSource<ValidationScheduleData>()!!.schedule.timeZone }
                    .build()
            )
            .field(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name("description")
                    .description("Readable form of the cron, such as \"Every 15 minutes\", or the cron itself")
                    .type(GraphQLNonNull(GraphQLString))
                    .dataFetcher { env -> env.getSource<ValidationScheduleData>()!!.schedule.description }
                    .build()
            )
            .field(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name("runsOn")
                    .description("Which build each scheduled run validates: SAME_BUILD (the build under test) or LATEST_BUILD (the latest build of the branch) (#2284)")
                    .type(GraphQLNonNull(GraphQLString))
                    .dataFetcher { env -> env.getSource<ValidationScheduleData>()!!.property.effectiveRunsOn().name }
                    .build()
            )
            .field(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name("triggerUrl")
                    .description("Optional link to the CI job running the validation, to start a run by hand (#2284)")
                    .type(GraphQLString)
                    .dataFetcher { env -> env.getSource<ValidationScheduleData>()!!.property.triggerUrl }
                    .build()
            )
            .field(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name("triggerText")
                    .description("Optional command to start a run by hand (#2284)")
                    .type(GraphQLString)
                    .dataFetcher { env -> env.getSource<ValidationScheduleData>()!!.property.triggerText }
                    .build()
            )
            .field(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name("nextExpectedRun")
                    .description(
                        "Next expected run for a build: the first fire time of the cron after the creation " +
                                "of the last run of the build for this validation stamp. Null when the build has no run."
                    )
                    .argument(
                        GraphQLArgument.newArgument()
                            .name(ARG_BUILD_ID)
                            .description("ID of the build")
                            .type(GraphQLNonNull(GraphQLInt))
                            .build()
                    )
                    .type(GQLScalarLocalDateTime.INSTANCE)
                    .dataFetcher { env ->
                        val data = env.getSource<ValidationScheduleData>()!!
                        val buildId: Int = env.getArgument(ARG_BUILD_ID)!!
                        val build = structureService.getBuild(ID.of(buildId))
                        structureService.getValidationRunsForBuildAndValidationStamp(build, data.validationStamp, 0, 1)
                            .firstOrNull()
                            ?.let { run -> data.schedule.nextAfter(run.signature.time) }
                    }
                    .build()
            )
            .build()
    }

    override fun getFields(
        projectEntityClass: Class<out ProjectEntity>,
        projectEntityType: ProjectEntityType,
    ): List<GraphQLFieldDefinition>? =
        if (projectEntityType == ProjectEntityType.VALIDATION_STAMP) {
            listOf(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name("validationSchedule")
                    .description("Schedule of the runs of the validation stamp, null when it has none")
                    .type(type)
                    .dataFetcher { env ->
                        val validationStamp: ValidationStamp = env.getSource()!!
                        // A stored schedule which no longer parses (a time zone gone from the JVM) shows as none
                        propertyService.getPropertyValue(validationStamp, ValidationSchedulePropertyType::class.java)
                            ?.let { property ->
                                runCatching { property.schedule() }.getOrNull()
                                    ?.let { ValidationScheduleData(validationStamp, property, it) }
                            }
                    }
                    .build()
            )
        } else {
            null
        }

    private data class ValidationScheduleData(
        val validationStamp: ValidationStamp,
        val property: ValidationScheduleProperty,
        val schedule: ValidationSchedule,
    )
}
