package net.nemerosa.ontrack.extension.jenkins

import net.nemerosa.ontrack.extension.support.AbstractPropertyType
import net.nemerosa.ontrack.model.support.ConfigurationPropertyType

abstract class AbstractJenkinsPropertyType<T : AbstractJenkinsProperty> protected constructor(
    extensionFeature: JenkinsExtensionFeature,
    protected val configurationService: JenkinsConfigurationService,
) : AbstractPropertyType<T>(extensionFeature), ConfigurationPropertyType<JenkinsConfiguration, T> {

    protected fun loadConfiguration(configurationName: String): JenkinsConfiguration =
        configurationService.getConfiguration(configurationName)

    @Suppress("UNUSED_PARAMETER")
    protected fun replaceConfiguration(
        configuration: JenkinsConfiguration,
        replacementFunction: (String) -> String,
    ): JenkinsConfiguration = configuration
}
