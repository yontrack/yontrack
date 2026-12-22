package net.nemerosa.ontrack.model.structure

interface ValidationRunStatusService {

    val validationRunStatusList: Collection<ValidationRunStatusID>

    fun getValidationRunStatus(id: String): ValidationRunStatusID

    fun getNextValidationRunStatusList(id: String): List<ValidationRunStatusID>

    val validationRunStatusRoots: List<ValidationRunStatusID>
        get() = validationRunStatusList.filter { it.isRoot }

    fun checkTransition(from: ValidationRunStatusID, to: ValidationRunStatusID)

}
