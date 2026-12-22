package net.nemerosa.ontrack.extension.general

/**
 * Type of a message. Serialized by its enum name.
 *
 * @property displayName Human-readable name
 * @property description Human-readable description
 */
enum class MessageType(
    val displayName: String,
    val description: String,
) {

    ERROR("Error", "Error message"),

    WARNING("Warning", "Warning message"),

    INFO("Info", "Information message");

}
