package net.nemerosa.ontrack.model.structure

interface DecorationService {

    /**
     * Gets the list of decorations for an entity.
     *
     * @param entity Entity to decorate
     * @return List of its decorations
     */
    fun getDecorations(entity: ProjectEntity): List<Decoration<*>>

}
