package net.nemerosa.ontrack.service.job

import net.nemerosa.ontrack.model.exceptions.NotFoundException

class JobNotFoundException(id: Long) : NotFoundException("Job not found: %d", id)
