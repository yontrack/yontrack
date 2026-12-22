package net.nemerosa.ontrack.repository

import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.structure.ValidationStampFilter
import java.util.Optional

interface ValidationStampFilterRepository {

    /**
     * Gets the list of global filters
     */
    val globalValidationStampFilters: List<ValidationStampFilter>

    /**
     * Gets the list of filters associated with a project
     *
     * @param project Project
     */
    fun getProjectValidationStampFilters(project: Project): List<ValidationStampFilter>

    /**
     * Gets the list of filters associated with a branch
     *
     * @param branch Branch
     */
    fun getBranchValidationStampFilters(branch: Branch): List<ValidationStampFilter>

    /**
     * Gets a validation stamp filter by name for a branch
     */
    fun getValidationStampFilterByName(branch: Branch, name: String): Optional<ValidationStampFilter>

    /**
     * Creates a filter
     */
    fun newValidationStampFilter(filter: ValidationStampFilter): ValidationStampFilter

    /**
     * Updates a filter
     */
    fun saveValidationStampFilter(filter: ValidationStampFilter)

    /**
     * Deletes a filter
     */
    fun deleteValidationStampFilter(filterId: ID): Ack

    /**
     * Loads a filter by ID
     */
    fun getValidationStampFilter(filterId: ID): ValidationStampFilter

    /**
     * Shares a filter with project
     */
    fun shareValidationStampFilter(filter: ValidationStampFilter, project: Project): ValidationStampFilter

    /**
     * Shares a filter globally
     */
    fun shareValidationStampFilter(filter: ValidationStampFilter): ValidationStampFilter
}
