package net.nemerosa.ontrack.extension.ai.provider

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import java.net.URI

/**
 * Checks shared by the factories of the real providers. A message names the property, never its
 * value.
 */
object AIProviderValidation {

    /**
     * Checks the options of every real provider: the timeout and the retries.
     */
    fun common(config: AIConfigProperties): List<String> = listOfNotNull(
        "${AIConfigProperties.TIMEOUT} must be greater than 0".takeIf {
            config.timeout.isZero || config.timeout.isNegative
        },
        "${AIConfigProperties.MAX_RETRIES} must not be negative".takeIf { config.maxRetries < 0 },
    )

    /**
     * A value which must be set.
     */
    fun required(kind: String, property: String, value: String): String? =
        "$property must be set for the $kind provider".takeIf { value.isBlank() }

    /**
     * An optional URL, which must be an absolute HTTP one when set.
     */
    fun url(property: String, value: String): String? =
        "$property must be an http or https URL".takeIf { value.isNotBlank() && !isHttpUrl(value) }

    /**
     * A number which must be positive.
     */
    fun positive(property: String, value: Int): String? =
        "$property must be greater than 0".takeIf { value <= 0 }

    private fun isHttpUrl(value: String): Boolean = try {
        val uri = URI(value.trim())
        (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrBlank()
    } catch (_: Exception) {
        false
    }
}
