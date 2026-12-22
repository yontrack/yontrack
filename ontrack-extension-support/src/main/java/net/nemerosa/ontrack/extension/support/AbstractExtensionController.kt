package net.nemerosa.ontrack.extension.support

import net.nemerosa.ontrack.model.extension.ExtensionFeature
import net.nemerosa.ontrack.model.extension.ExtensionFeatureDescription

abstract class AbstractExtensionController<F : ExtensionFeature>(
    protected val feature: F,
) {

    /**
     * Description of the extension feature. The implementations map it to a REST end point,
     * hence a function and not a property.
     */
    abstract fun getDescription(): ExtensionFeatureDescription

}
