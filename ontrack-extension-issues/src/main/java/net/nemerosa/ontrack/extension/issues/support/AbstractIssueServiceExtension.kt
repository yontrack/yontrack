package net.nemerosa.ontrack.extension.issues.support

import net.nemerosa.ontrack.extension.issues.IssueServiceExtension
import net.nemerosa.ontrack.extension.support.AbstractExtension
import net.nemerosa.ontrack.model.extension.ExtensionFeature

/**
 * Convenient implementation for most of the issue services.
 *
 * @param id   The unique ID for this service.
 * @param name The display name for this service.
 */
abstract class AbstractIssueServiceExtension protected constructor(
    extensionFeature: ExtensionFeature,
    override val id: String,
    override val name: String,
) : AbstractExtension(extensionFeature), IssueServiceExtension
