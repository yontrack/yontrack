package net.nemerosa.ontrack.model.exceptions

import net.nemerosa.ontrack.common.BaseException
import java.io.File

class CannotCreateWorkingDirException(dir: File, ex: Exception) :
    BaseException(ex, "Cannot create working directory at $dir")
