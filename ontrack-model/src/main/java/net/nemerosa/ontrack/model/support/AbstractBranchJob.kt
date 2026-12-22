package net.nemerosa.ontrack.model.support

import net.nemerosa.ontrack.job.Job
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.StructureService

abstract class AbstractBranchJob protected constructor(
    private val structureService: StructureService,
    private val branch: Branch,
) : Job {

    override val isDisabled: Boolean get() = branch.isDisabled || branch.project.isDisabled

    override val isValid: Boolean get() =
        structureService.findBranchByName(branch.project.name, branch.name).isPresent

}
