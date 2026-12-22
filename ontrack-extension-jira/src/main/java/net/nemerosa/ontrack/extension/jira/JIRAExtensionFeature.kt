package net.nemerosa.ontrack.extension.jira

import net.nemerosa.ontrack.extension.support.AbstractExtensionFeature
import net.nemerosa.ontrack.model.extension.ExtensionFeatureOptions
import org.springframework.stereotype.Component

@Component
class JIRAExtensionFeature : AbstractExtensionFeature(
    "jira",
    "JIRA",
    "Provides links with JIRA",
    ExtensionFeatureOptions.DEFAULT.withGui(true)
)
