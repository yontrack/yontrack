package net.nemerosa.ontrack.service

import net.nemerosa.ontrack.model.security.ProjectView
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.security.ValidationRunCreate
import net.nemerosa.ontrack.model.structure.*
import net.nemerosa.ontrack.repository.ValidationRunStartRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import net.nemerosa.ontrack.model.exceptions.ValidationRunStartURLException
import java.net.URI
import java.time.LocalDateTime

@Service
@Transactional
class ValidationRunStartServiceImpl(
    private val securityService: SecurityService,
    private val structureService: StructureService,
    private val validationRunStartRepository: ValidationRunStartRepository,
) : ValidationRunStartService {

    override fun startValidationRun(
        build: Build,
        validationStampName: String,
        url: String?,
        dateTime: LocalDateTime?,
    ): ValidationRunStart {
        // Same authorization as for creating a validation run, checked before any stamp is created
        securityService.checkProjectFunction(build, ValidationRunCreate::class.java)
        val actualUrl = url?.trim()?.takeIf { it.isNotEmpty() }?.also(::checkUrl)
        // Same resolution of the validation stamp as for a validation run
        val validationStamp = structureService.getOrCreateValidationStamp(build.branch, validationStampName)
        val start = ValidationRunStart(
            buildId = build.id(),
            validationStampId = validationStamp.id(),
            signature = securityService.currentSignature.withTime(dateTime),
            url = actualUrl,
        )
        validationRunStartRepository.saveValidationRunStart(start)
        return start
    }

    /**
     * The link is shown as a link in the UI: HTTP(S) only, and it must fit its column.
     */
    private fun checkUrl(url: String) {
        if (url.length > MAX_URL_LENGTH) {
            throw ValidationRunStartURLException(url, "longer than $MAX_URL_LENGTH characters")
        }
        val scheme = runCatching { URI(url).scheme }.getOrNull()?.lowercase()
        if (scheme != "http" && scheme != "https") {
            throw ValidationRunStartURLException(url, "not an http or https URL")
        }
    }

    @Transactional(readOnly = true)
    override fun getValidationRunStarts(build: Build): List<ValidationRunStart> {
        securityService.checkProjectFunction(build, ProjectView::class.java)
        return validationRunStartRepository.getValidationRunStarts(build.id())
    }

    @Transactional(readOnly = true)
    override fun getBranchValidationRunStarts(branch: Branch, fromBuildId: Int): List<ValidationRunStart> {
        securityService.checkProjectFunction(branch, ProjectView::class.java)
        return validationRunStartRepository.getBranchValidationRunStarts(branch.id(), fromBuildId)
    }

    companion object {
        /**
         * Length of the URL column of `VALIDATION_RUN_STARTS`.
         */
        const val MAX_URL_LENGTH = 500
    }
}
