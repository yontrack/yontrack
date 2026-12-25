package net.nemerosa.ontrack.extension.general

import tools.jackson.databind.JsonNode
import net.nemerosa.ontrack.extension.support.AbstractPropertyType
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.model.json.schema.JsonType
import net.nemerosa.ontrack.model.json.schema.JsonTypeBuilder
import net.nemerosa.ontrack.model.json.schema.toType
import net.nemerosa.ontrack.model.security.ProjectConfig
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.structure.ProjectEntity
import net.nemerosa.ontrack.model.structure.ProjectEntityType
import org.springframework.stereotype.Component

/**
 * Explicit timeout of a validation stamp (#2292).
 *
 * Never rename this class: its fully qualified name is the storage ID of the property.
 */
@Component
class ValidationTimeoutPropertyType(
    extensionFeature: GeneralExtensionFeature,
) : AbstractPropertyType<ValidationTimeoutProperty>(extensionFeature) {

    override val name: String = "Validation timeout"

    override val description: String =
        "Time after which a validation which has not reported is stuck, replacing the limit learned from the history of the stamp - for stamps without enough history, or whose history misleads."

    override val supportedEntityTypes: Set<ProjectEntityType> = setOf(ProjectEntityType.VALIDATION_STAMP)

    override fun createConfigJsonType(jsonTypeBuilder: JsonTypeBuilder): JsonType =
        jsonTypeBuilder.toType(ValidationTimeoutProperty::class)

    override fun canEdit(entity: ProjectEntity, securityService: SecurityService): Boolean =
        securityService.isProjectFunctionGranted(entity, ProjectConfig::class.java)

    override fun canView(entity: ProjectEntity, securityService: SecurityService): Boolean = true

    override fun fromClient(node: JsonNode): ValidationTimeoutProperty = fromStorage(node).validate()

    override fun fromStorage(node: JsonNode): ValidationTimeoutProperty = node.parse()

    override fun replaceValue(
        value: ValidationTimeoutProperty,
        replacementFunction: (String) -> String,
    ) = value
}
