package net.nemerosa.ontrack.model.buildfilter

import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.exceptions.BuildFilterNotFoundException
import net.nemerosa.ontrack.model.exceptions.BuildFilterNotLoggedException
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.ID
import tools.jackson.databind.JsonNode

/**
 * Management of build filters.
 */
interface BuildFilterService {

    /**
     * Gets the default filter to use when none is defined.
     */
    fun defaultFilterProviderData(): BuildFilterProviderData<*>

    /**
     * Gets the list of forms to create new filters
     *
     * @param branchId Branch to get the forms for
     * @return List of forms
     */
    fun getBuildFilterForms(branchId: ID): Collection<BuildFilterForm>

    /**
     * Builds a last promotion filter
     */
    fun lastPromotedBuildsFilterData(): BuildFilterProviderData<*>

    /**
     * Builds a standard build filter
     */
    fun standardFilterProviderData(count: Int): StandardFilterProviderDataBuilder

    /**
     * Builds a standard build filter given its parameters as a JSON node
     */
    fun standardFilterProviderData(node: JsonNode): BuildFilterProviderData<*>

    /**
     * Gets the list of all existing filters.
     *
     * @param branchId Branch to get the filters for
     * @return List of filters
     */
    fun getBuildFilters(branchId: ID): Collection<BuildFilterResource<*>>

    /**
     * Gets a build filter provider for the given type.
     *
     * @param filterType Qualified type for the filter
     * @param parameters Parameters for the filter
     * @return Actual filter to use
     * @throws BuildFilterProviderNotFoundException    If the type cannot be resolved
     * @throws BuildFilterProviderDataParsingException If the parameters cannot be parsed
     */
    fun <T> getBuildFilterProviderData(filterType: String, parameters: JsonNode): BuildFilterProviderData<T>

    /**
     * Gets a build filter provider for the given type.
     *
     * @param filterType Qualified type for the filter
     * @param parameters Parameters for the filter
     * @return Actual filter to use
     * @throws BuildFilterProviderNotFoundException    If the type cannot be resolved
     * @throws BuildFilterProviderDataParsingException If the parameters cannot be parsed
     */
    fun <T> getBuildFilterProviderData(filterType: String, parameters: T): BuildFilterProviderData<T>

    /**
     * Validates the data for the given type.
     *
     * @param branch     Branch used for the validation
     * @param filterType Qualified type for the filter
     * @param parameters Parameters for the filter
     * @return Error message or `null` if OK
     */
    fun validateBuildFilterProviderData(branch: Branch, filterType: String, parameters: JsonNode): String?

    /**
     * Gets the form to edit an existing filter.
     *
     * @param branchId Branch to get the form on
     * @param name     name of the filter on the branch
     * @return An edition form
     * @throws BuildFilterNotFoundException  If the filter is not defined
     * @throws BuildFilterNotLoggedException If the user is not logged
     */
    @Throws(BuildFilterNotFoundException::class, BuildFilterNotLoggedException::class)
    fun getEditionForm(branchId: ID, name: String): BuildFilterForm

    /**
     * Saves a filter for a branch. This method does nothing if the user is not logged,
     * or if the filter type is not found, or if the parameters are not valid.
     *
     * @param branchId   Branch to save the filter for
     * @param shared     If the filter must be shared in the branch (needs specific authorisation)
     * @param name       Name of the filter
     * @param type       Type of the filter
     * @param parameters Parameters for the filter
     */
    fun saveFilter(branchId: ID, shared: Boolean, name: String, type: String, parameters: JsonNode): Ack

    /**
     * Deletes a filter for a branch. This method does nothing if the user is not logged,
     * or if the filter is not found.
     *
     * @param branchId Branch to save the filter for
     * @param name     Name of the filter
     */
    fun deleteFilter(branchId: ID, name: String): Ack

    /**
     * Copies all the filters from one branch to another
     */
    fun copyToBranch(sourceBranchId: ID, targetBranchId: ID)

}
