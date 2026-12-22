package net.nemerosa.ontrack.extension.git.model

import net.nemerosa.ontrack.common.BaseException
import net.nemerosa.ontrack.model.structure.ID

class GitProjectNotConfiguredException(projectId: ID) :
    BaseException("Project %s is not configured for Git.", projectId)
