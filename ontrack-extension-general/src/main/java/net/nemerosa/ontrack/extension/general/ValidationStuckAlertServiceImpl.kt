package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.model.events.EventPostService
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.settings.CachedSettingsService
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.StructureService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.LocalDateTime

@Service
class ValidationStuckAlertServiceImpl(
    private val securityService: SecurityService,
    private val structureService: StructureService,
    private val cachedSettingsService: CachedSettingsService,
    private val validationExpectationService: ValidationExpectationService,
    private val validationStuckAlertRepository: ValidationStuckAlertRepository,
    private val eventPostService: EventPostService,
) : ValidationStuckAlertService {

    private val logger = LoggerFactory.getLogger(ValidationStuckAlertServiceImpl::class.java)

    override fun scan(): ValidationStuckAlertScan {
        val settings = cachedSettingsService.getCachedSettings(ValidationStuckAlertSettings::class.java)
        if (!settings.enabled) {
            return ValidationStuckAlertScan.NONE
        }
        val now = Time.now()
        return securityService.asAdmin(REASON) {
            validationStuckAlertRepository.getActiveBranchIds(now.minusDays(settings.activityDays.toLong()))
                .fold(ValidationStuckAlertScan.NONE) { scan, branchId ->
                    // One branch failing does not stop the others
                    val result = try {
                        structureService.findBranchByID(ID.of(branchId))
                            ?.let { scanBranch(it) }
                            ?: ValidationStuckAlertScan.NONE
                    } catch (any: Exception) {
                        logger.error("[validation-stuck] Cannot scan branch $branchId", any)
                        ValidationStuckAlertScan.NONE
                    }
                    scan + result
                }
        }
    }

    override fun scanBranch(branch: Branch, now: LocalDateTime): ValidationStuckAlertScan =
        securityService.asAdmin(REASON) {
            val expectations = validationExpectationService.getBranchExpectations(branch).byBuild
            val stuck = expectations.filterValues { list -> list.any { it.state == ValidationExpectationState.STUCK } }
            if (stuck.isEmpty()) {
                ValidationStuckAlertScan(branches = 1, notified = 0, recorded = 0)
            } else {
                val alerts = validationStuckAlertRepository.getAlerts(stuck.keys)
                var notified = 0
                var recorded = 0
                stuck.forEach { (buildId, list) ->
                    list.forEach { expectation ->
                        val stampId = expectation.validationStampId
                        val decision = ValidationStuckAlerts.decide(now, expectation, alerts[buildId to stampId])
                        if (decision != ValidationStuckAlertDecision.NONE) {
                            val notify = decision == ValidationStuckAlertDecision.NOTIFY
                            // Posted before it is recorded: an event which fails is tried again at the next scan
                            if (notify) {
                                val build = structureService.getBuild(ID.of(buildId))
                                val validationStamp = structureService.getValidationStamp(ID.of(stampId))
                                eventPostService.post(
                                    ValidationStuckEvents.validationStuck(build, validationStamp, expectation)
                                )
                                notified++
                            } else {
                                recorded++
                            }
                            // Never before the activity seen: a start read after the scan began must not
                            // re-arm the alert it has just given
                            val activity = expectation.lastActivity
                            validationStuckAlertRepository.saveAlert(
                                ValidationStuckAlert(
                                    buildId = buildId,
                                    validationStampId = stampId,
                                    reason = expectation.stuckReason ?: ValidationExpectationStuckReason.LIMIT,
                                    recordedAt = if (activity != null && activity.isAfter(now)) activity else now,
                                    notified = notify,
                                )
                            )
                        }
                    }
                }
                ValidationStuckAlertScan(branches = 1, notified = notified, recorded = recorded)
            }
        }

    companion object {
        /**
         * Why the scan reads the branches as administrator.
         */
        const val REASON = "validation-stuck-alerts"
    }
}
