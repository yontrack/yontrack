package net.nemerosa.ontrack.extension.git.model

import net.nemerosa.ontrack.common.BaseException
import net.nemerosa.ontrack.model.structure.ID

class GitBranchNotConfiguredException(branchId: ID) :
    BaseException("Branch %s is not configured for Git.", branchId)
