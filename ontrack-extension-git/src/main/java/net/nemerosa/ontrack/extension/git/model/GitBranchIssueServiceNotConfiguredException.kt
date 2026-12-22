package net.nemerosa.ontrack.extension.git.model

import net.nemerosa.ontrack.common.BaseException
import net.nemerosa.ontrack.model.structure.ID

class GitBranchIssueServiceNotConfiguredException(branchId: ID) :
    BaseException("Branch %s has no issue service configured for Git.", branchId)
