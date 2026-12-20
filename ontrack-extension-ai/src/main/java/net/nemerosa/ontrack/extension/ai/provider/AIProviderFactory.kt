package net.nemerosa.ontrack.extension.ai.provider

import net.nemerosa.ontrack.extension.ai.AIConfigProperties

/**
 * Builds the [AIProvider] of one kind from the static configuration.
 *
 * A factory is a bean only when the assistant is enabled ([ConditionalOnAIEnabled]), and is the
 * only place where the client of a provider is built.
 *
 * A real provider never passes a missing endpoint or credential on to its SDK: the SDKs fall back
 * to environment variables (`ANTHROPIC_API_KEY`, the AWS credentials chain...) when given a null,
 * and the `ontrack.config.extension.ai.*` properties must be the only source (ADR 0025).
 * [validate] reports such a missing value instead.
 */
interface AIProviderFactory {

    /**
     * Kind of the provider, the value of `ontrack.config.extension.ai.provider` selecting it.
     */
    val kind: String

    /**
     * Checks the part of the configuration which is specific to this kind.
     *
     * @param config Configuration of the assistant
     * @return What is missing or wrong, one message per problem, naming the property. Empty when
     * the configuration is complete. A message never contains the value of a secret.
     */
    fun validate(config: AIConfigProperties): List<String>

    /**
     * Builds the provider. Called only once [validate] has found no problem.
     */
    fun create(config: AIConfigProperties): AIProvider

}
