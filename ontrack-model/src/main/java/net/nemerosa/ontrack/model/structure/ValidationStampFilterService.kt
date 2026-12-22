package net.nemerosa.ontrack.model.structure

import net.nemerosa.ontrack.model.Ack
import java.util.Optional

/**
 * Accessing the [ValidationStampFilter] at all levels, and managing them.
 */
interface ValidationStampFilterService {

    /**
     * Gets the list of global filters
     */
    val globalValidationStampFilters: List<ValidationStampFilter>

    /**
     * Gets the list of filters associated with a project
     *
     * @param project    Project
     * @param includeAll `true` if the global filters must be included as well
     */
    fun getProjectValidationStampFilters(project: Project, includeAll: Boolean): List<ValidationStampFilter>

    /**
     * Gets the list of filters associated with a branch
     *
     * @param branch     Branch
     * @param includeAll `true` if the project filters and global filters must be included as well
     */
    fun getBranchValidationStampFilters(branch: Branch, includeAll: Boolean): List<ValidationStampFilter>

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
    fun deleteValidationStampFilter(filter: ValidationStampFilter): Ack

    /**
     * Shares a filter with project
     */
    fun shareValidationStampFilter(filter: ValidationStampFilter, project: Project): ValidationStampFilter

    /**
     * Shares a filter globally
     */
    fun shareValidationStampFilter(filter: ValidationStampFilter): ValidationStampFilter

    /**
     * Gets a validation stamp filter by ID
     */
    fun getValidationStampFilter(id: ID): ValidationStampFilter

}
