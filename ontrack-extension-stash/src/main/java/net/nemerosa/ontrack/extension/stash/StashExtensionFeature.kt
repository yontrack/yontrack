package net.nemerosa.ontrack.extension.stash

import net.nemerosa.ontrack.extension.git.GitExtensionFeature
import net.nemerosa.ontrack.extension.support.AbstractExtensionFeature
import net.nemerosa.ontrack.model.extension.ExtensionFeatureOptions
import org.springframework.stereotype.Component

@Component
class StashExtensionFeature(
    gitExtensionFeature: GitExtensionFeature,
) : AbstractExtensionFeature(
    "stash",
    "Bitbucket Server",
    "Support for Atlassian Bitbucket Server",
    ExtensionFeatureOptions.DEFAULT
        .withGui(true)
        .withDependency(gitExtensionFeature)
)
