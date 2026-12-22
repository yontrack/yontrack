package net.nemerosa.ontrack.model.extension

import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.PropertyType
import net.nemerosa.ontrack.model.structure.ValidationStamp
import java.util.Optional

interface ValidationStampPropertyType<T> : PropertyType<T> {

    fun getOrCreateValidationStamp(value: T, branch: Branch, validationStampName: String): Optional<ValidationStamp>

}
