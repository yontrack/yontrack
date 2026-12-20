package net.nemerosa.ontrack.extension.ai.provider

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty

/**
 * A bean which exists only when the assistant is enabled (`ontrack.config.extension.ai.enabled`):
 * the provider factories and the provider itself. When it is not, nothing of the engine is
 * reachable and no provider is built.
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@ConditionalOnProperty(name = [AIConfigProperties.ENABLED], havingValue = "true")
annotation class ConditionalOnAIEnabled
