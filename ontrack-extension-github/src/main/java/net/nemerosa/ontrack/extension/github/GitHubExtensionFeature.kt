package net.nemerosa.ontrack.extension.github

import net.nemerosa.ontrack.extension.git.GitExtensionFeature
import net.nemerosa.ontrack.extension.support.AbstractExtensionFeature
import net.nemerosa.ontrack.model.extension.ExtensionFeatureOptions
import org.springframework.stereotype.Component

@Component
class GitHubExtensionFeature(
    gitExtensionFeature: GitExtensionFeature,
) : AbstractExtensionFeature(
    "github",
    "GitHub",
    "Support for GitHub",
    ExtensionFeatureOptions.DEFAULT
        .withGui(true)
        .withDependency(gitExtensionFeature)
)
