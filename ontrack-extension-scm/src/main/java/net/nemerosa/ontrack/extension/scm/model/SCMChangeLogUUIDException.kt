package net.nemerosa.ontrack.extension.scm.model

import net.nemerosa.ontrack.model.exceptions.InputException

class SCMChangeLogUUIDException(uuid: String) : InputException(
    "The change log with UUID %s has been requested but not found. " +
            "It was either invalid or not valid any longer.",
    uuid
)
