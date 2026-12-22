package net.nemerosa.ontrack.model.structure

import java.util.function.Function

/**
 * Enumeration of all [ProjectEntity] types together
 * with the way to load them from the [StructureService] service.
 */
enum class ProjectEntityType(
    val displayName: String,
    private val entityFn: (StructureService, ID) -> ProjectEntity,
    private val findEntityFn: (StructureService, ID) -> ProjectEntity?,
) {

    PROJECT("project", StructureService::getProject, StructureService::findProjectByID),
    BRANCH("branch", StructureService::getBranch, StructureService::findBranchByID),
    PROMOTION_LEVEL("promotion level", StructureService::getPromotionLevel, StructureService::findPromotionLevelByID),
    VALIDATION_STAMP("validation stamp", StructureService::getValidationStamp, StructureService::findValidationStampByID),
    BUILD("build", StructureService::getBuild, StructureService::findBuildByID),
    PROMOTION_RUN("promotion run", StructureService::getPromotionRun, StructureService::findPromotionRunByID),
    VALIDATION_RUN("validation run", StructureService::getValidationRun, StructureService::findValidationRunByID);

    fun getFindEntityFn(structureService: StructureService): Function<ID, ProjectEntity?> =
        Function { id -> findEntityFn(structureService, id) }

    fun getEntityFn(structureService: StructureService): Function<ID, ProjectEntity> =
        Function { id -> entityFn(structureService, id) }

}
