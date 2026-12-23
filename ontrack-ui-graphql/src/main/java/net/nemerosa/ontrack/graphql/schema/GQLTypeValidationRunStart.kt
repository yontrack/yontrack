package net.nemerosa.ontrack.graphql.schema

import graphql.schema.GraphQLObjectType
import graphql.schema.GraphQLObjectType.newObject
import graphql.schema.GraphQLTypeReference
import net.nemerosa.ontrack.graphql.support.GQLScalarLocalDateTime
import net.nemerosa.ontrack.graphql.support.getTypeDescription
import net.nemerosa.ontrack.graphql.support.intField
import net.nemerosa.ontrack.graphql.support.stringField
import net.nemerosa.ontrack.graphql.support.toNotNull
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.StructureService
import net.nemerosa.ontrack.model.structure.ValidationRunStart
import org.springframework.stereotype.Component

/**
 * Start of a validation, reported by its pipeline (#2291).
 */
@Component
class GQLTypeValidationRunStart(
    private val creation: GQLTypeCreation,
    private val structureService: StructureService,
) : GQLType {

    override val typeName: String get() = VALIDATION_RUN_START

    override fun createType(cache: GQLTypeCache): GraphQLObjectType =
        newObject()
            .name(VALIDATION_RUN_START)
            .description(getTypeDescription(ValidationRunStart::class))
            .intField("buildId", "ID of the build")
            .field {
                it.name("validationStamp")
                    .description("Validation stamp which is started")
                    .type(GraphQLTypeReference(GQLTypeValidationStamp.VALIDATION_STAMP).toNotNull())
                    .dataFetcher { env ->
                        val start: ValidationRunStart = env.getSource()!!
                        structureService.getValidationStamp(ID.of(start.validationStampId))
                    }
            }
            .field {
                it.name("startedAt")
                    .description("When the validation started")
                    .type(GQLScalarLocalDateTime.INSTANCE.toNotNull())
                    .dataFetcher { env -> env.getSource<ValidationRunStart>()!!.signature.time }
            }
            .field {
                it.name("creation")
                    .description("When the validation started, and who reported it")
                    .type(creation.typeRef.toNotNull())
                    .dataFetcher(GQLTypeCreation.dataFetcher(ValidationRunStart::signature))
            }
            .stringField("url", "Link to the pipeline run, if any")
            .build()

    companion object {
        const val VALIDATION_RUN_START = "ValidationRunStart"
    }
}
