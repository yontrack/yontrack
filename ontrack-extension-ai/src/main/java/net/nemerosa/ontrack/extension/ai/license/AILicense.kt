package net.nemerosa.ontrack.extension.ai.license

import net.nemerosa.ontrack.extension.ai.license.AILicensedFeatureProvider.Companion.FEATURE_AI
import net.nemerosa.ontrack.extension.license.control.LicenseControlService
import net.nemerosa.ontrack.extension.license.control.LicenseFeatureException
import org.springframework.stereotype.Component

/**
 * Checks of the licence for the AI assistant.
 */
@Component
class AILicense(
    private val licenseControlService: LicenseControlService,
) {

    /**
     * Whether the licence allows the assistant. Read on every call, never cached: a licence which
     * lapses stops the assistant at once.
     */
    val aiEnabled: Boolean
        get() = licenseControlService.isFeatureEnabled(FEATURE_AI)

    /**
     * Checks that the licence allows the assistant.
     *
     * @throws LicenseFeatureException When it does not
     */
    fun checkAI() {
        if (!aiEnabled) {
            throw LicenseFeatureException(FEATURE_AI)
        }
    }
}
