package net.nemerosa.ontrack.model.support

import net.nemerosa.ontrack.model.structure.PropertyType

interface ConfigurationPropertyType<C : Configuration<C>, T : ConfigurationProperty<C>> : PropertyType<T>
