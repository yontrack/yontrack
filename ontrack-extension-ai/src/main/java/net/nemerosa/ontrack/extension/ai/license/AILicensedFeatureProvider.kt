package net.nemerosa.ontrack.extension.ai.license

import net.nemerosa.ontrack.extension.license.LicensedFeatureProvider
import net.nemerosa.ontrack.extension.license.ProvidedLicensedFeature
import org.springframework.stereotype.Component

/**
 * The licensed feature of the AI assistant: one boolean feature, with no licence data.
 *
 * The configurable widget and its designer page are not licensed; the assistant on top of them is
 * (ADR 0025). Every licensed feature is enabled by the development licence, and therefore in the
 * dev profile and in every test stack.
 */
@Component
class AILicensedFeatureProvider : LicensedFeatureProvider {

    override val providedFeatures: List<ProvidedLicensedFeature> = listOf(
        ProvidedLicensedFeature(
            id = FEATURE_AI,
            name = FEATURE_AI_NAME,
        )
    )

    companion object {
        /** ID of the licensed feature of the AI assistant */
        const val FEATURE_AI = "extension.ai"

        /** Display name of the licensed feature of the AI assistant */
        const val FEATURE_AI_NAME = "AI assistant"
    }
}
