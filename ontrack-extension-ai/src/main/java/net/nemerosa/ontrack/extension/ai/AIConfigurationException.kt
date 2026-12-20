package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.common.BaseException

/**
 * The assistant is enabled but its configuration is incomplete or wrong: Yontrack does not start.
 */
class AIConfigurationException(problems: List<String>) : BaseException(
    "The AI assistant is enabled (${AIConfigProperties.ENABLED}) but its configuration is incomplete:\n" +
            problems.joinToString("\n") { "- $it" }
)
