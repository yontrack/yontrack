package net.nemerosa.ontrack.extension.config.model

import net.nemerosa.ontrack.common.api.APIDescription

@APIDescription("Validation stamp configuration")
data class ValidationStampConfiguration(
    @APIDescription("Name of the validation stamp")
    val name: String,
    @APIDescription("Description of the validation stamp")
    val description: String = "",
    @APIDescription("Data configuration")
    val validationStampDataConfiguration: ValidationStampDataConfiguration? = null,
    @APIDescription("Properties of the validation stamp")
    override val properties: List<PropertyConfiguration> = emptyList(),
) : PropertiesConfiguration {

    companion object {
        /**
         * Reserved key for the description in the CI configuration of a validation
         */
        const val DESCRIPTION = "description"

        /**
         * Reserved key for the properties in the CI configuration of a validation
         */
        const val PROPERTIES = "properties"
    }

    fun merge(other: ValidationStampConfiguration) = ValidationStampConfiguration(
        name = name,
        description = other.description.takeIf { it.isNotBlank() } ?: description,
        validationStampDataConfiguration = other.validationStampDataConfiguration ?: validationStampDataConfiguration,
        properties = mergeProperties(properties, other.properties),
    )
}
