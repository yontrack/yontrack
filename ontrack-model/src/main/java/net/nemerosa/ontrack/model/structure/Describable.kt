package net.nemerosa.ontrack.model.structure

/**
 * For an object which can have an ID, a name and a description.
 */
interface Describable {

    val id: String

    val name: String

    val description: String

    fun toDescription(): Description = Description(
        id,
        name,
        description,
    )

}
