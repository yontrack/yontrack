package net.nemerosa.ontrack.extension.git.service

import net.nemerosa.ontrack.extension.git.model.BuildGitCommitLink
import org.springframework.stereotype.Service

@Service
class BuildGitCommitLinkServiceImpl(
    // TODO Fetches extensions
    override val links: List<BuildGitCommitLink<*>>,
) : BuildGitCommitLinkService {

    override fun findLink(id: String): BuildGitCommitLink<*>? =
        links.firstOrNull { it.id == id }
}
