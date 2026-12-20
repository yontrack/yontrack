package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.extension.support.AbstractExtensionFeature
import net.nemerosa.ontrack.model.extension.ExtensionFeatureOptions
import org.springframework.stereotype.Component

/**
 * The AI assistant: Yontrack calls a model itself, through the provider chosen by the deployer
 * (ADR 0025).
 *
 * The feature itself is always there; what it does is behind [AIConfigProperties.ENABLED], off by
 * default, and behind the licensed feature
 * [extension.ai][net.nemerosa.ontrack.extension.ai.license.AILicensedFeatureProvider.FEATURE_AI].
 */
@Component
class AIExtensionFeature : AbstractExtensionFeature(
    id = "ai",
    name = "AI assistant",
    description = "Assistants calling a model, through the provider chosen by the deployer",
    options = ExtensionFeatureOptions.DEFAULT,
)
