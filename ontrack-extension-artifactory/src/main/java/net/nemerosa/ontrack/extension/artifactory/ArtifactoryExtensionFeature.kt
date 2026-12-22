package net.nemerosa.ontrack.extension.artifactory

import net.nemerosa.ontrack.extension.support.AbstractExtensionFeature
import net.nemerosa.ontrack.model.extension.ExtensionFeatureOptions
import org.springframework.stereotype.Component

@Component
class ArtifactoryExtensionFeature : AbstractExtensionFeature(
    "artifactory",
    "Artifactory",
    "Support for Artifactory",
    ExtensionFeatureOptions.DEFAULT.withGui(true)
)
