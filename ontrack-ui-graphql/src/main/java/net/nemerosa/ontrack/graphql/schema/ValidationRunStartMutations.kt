package net.nemerosa.ontrack.graphql.schema

import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.graphql.support.TypedMutationProvider
import net.nemerosa.ontrack.model.exceptions.BuildNotFoundException
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.StructureService
import net.nemerosa.ontrack.model.structure.ValidationRunStart
import net.nemerosa.ontrack.model.structure.ValidationRunStartService
import org.springframework.stereotype.Component
import java.time.LocalDateTime
import kotlin.jvm.optionals.getOrNull

/**
 * Reporting a validation as started by its pipeline (#2291).
 */
@Component
class ValidationRunStartMutations(
    private val structureService: StructureService,
    private val validationRunStartService: ValidationRunStartService,
) : TypedMutationProvider() {

    override val mutations: List<Mutation> = listOf(
        simpleMutation(
            name = START_VALIDATION_RUN_FOR_BUILD_BY_NAME,
            description = "Reports a validation of a build, identified by its name, as started by its pipeline. The latest start of a validation replaces the previous one.",
            input = StartValidationRunInput::class,
            outputName = "validationRunStart",
            outputDescription = "Start of the validation",
            outputType = ValidationRunStart::class,
        ) { input ->
            val build = structureService.findBuildByName(input.project, input.branch, input.build)
                .getOrNull()
                ?: throw BuildNotFoundException(input.project, input.branch, input.build)
            start(build, input)
        },
        simpleMutation(
            name = START_VALIDATION_RUN_FOR_BUILD_BY_ID,
            description = "Reports a validation of a build, identified by its ID, as started by its pipeline. The latest start of a validation replaces the previous one.",
            input = StartValidationRunByIdInput::class,
            outputName = "validationRunStart",
            outputDescription = "Start of the validation",
            outputType = ValidationRunStart::class,
        ) { input ->
            start(structureService.getBuild(ID.of(input.buildId)), input)
        },
    )

    private fun start(build: Build, input: ValidationRunStartInput): ValidationRunStart =
        validationRunStartService.startValidationRun(
            build = build,
            validationStampName = input.validationStamp,
            url = input.url,
            dateTime = input.dateTime,
        )

    companion object {
        const val START_VALIDATION_RUN_FOR_BUILD_BY_NAME = "startValidationRun"
        const val START_VALIDATION_RUN_FOR_BUILD_BY_ID = "startValidationRunById"
    }
}

interface ValidationRunStartInput {
    val validationStamp: String
    val url: String?
    val dateTime: LocalDateTime?
}

class StartValidationRunInput(
    @APIDescription("Project name")
    val project: String,
    @APIDescription("Branch name")
    val branch: String,
    @APIDescription("Build name")
    val build: String,
    @APIDescription("Validation stamp name")
    override val validationStamp: String,
    @APIDescription("Link to the pipeline run")
    override val url: String?,
    @APIDescription("When the validation started - now by default")
    override val dateTime: LocalDateTime?,
) : ValidationRunStartInput

class StartValidationRunByIdInput(
    @APIDescription("Build ID")
    val buildId: Int,
    @APIDescription("Validation stamp name")
    override val validationStamp: String,
    @APIDescription("Link to the pipeline run")
    override val url: String?,
    @APIDescription("When the validation started - now by default")
    override val dateTime: LocalDateTime?,
) : ValidationRunStartInput
