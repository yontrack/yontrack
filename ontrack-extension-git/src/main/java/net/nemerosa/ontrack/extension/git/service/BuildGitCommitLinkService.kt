package net.nemerosa.ontrack.extension.git.service

import net.nemerosa.ontrack.extension.git.model.BuildGitCommitLink
import net.nemerosa.ontrack.extension.git.model.BuildGitCommitLinkNotFoundException

interface BuildGitCommitLinkService {

    /**
     * List of links
     */
    val links: List<BuildGitCommitLink<*>>

    /**
     * Gets a link using its ID.
     *
     * @return Link or `null` if not found
     */
    fun findLink(id: String): BuildGitCommitLink<*>?

    /**
     * Gets a link using its ID and fails if not found.
     *
     * @throws BuildGitCommitLinkNotFoundException If not found
     */
    fun getLink(id: String): BuildGitCommitLink<*> =
        findLink(id) ?: throw BuildGitCommitLinkNotFoundException(id)

}
