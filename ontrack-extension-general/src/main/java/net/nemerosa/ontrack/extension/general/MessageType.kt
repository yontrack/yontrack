package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.model.structure.Describable

enum class MessageType(
    private val displayName: String,
    private val displayDescription: String,
) : Describable {

    ERROR("Error", "Error message"),

    WARNING("Warning", "Warning message"),

    INFO("Info", "Information message");

    override fun getId(): String = name

    override fun getName(): String = displayName

    override fun getDescription(): String = displayDescription

}
