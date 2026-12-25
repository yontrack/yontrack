package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.model.events.*
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.ValidationStamp

/**
 * Event posted when an expected validation is stuck (#2293), by the same rules as the branch page.
 */
object ValidationStuckEvents {

    const val EVENT_REASON = "REASON"
    const val EVENT_STUCK_REASON = "STUCK_REASON"
    const val EVENT_ELAPSED_MINUTES = "ELAPSED_MINUTES"
    const val EVENT_LIMIT_MINUTES = "LIMIT_MINUTES"
    const val EVENT_LIMIT_FROM = "LIMIT_FROM"
    const val EVENT_STUCK_SINCE = "STUCK_SINCE"

    val VALIDATION_STUCK: EventType = SimpleEventType(
        id = "validation_stuck",
        template = $$"""
            Validation ${validationStamp} on build ${build} of ${project}/${branch} is stuck: ${$$EVENT_REASON}.
        """.trimIndent(),
        description = "When a validation which a build is expected to get is stuck - by the rules of the branch " +
                "page: beyond its timeout or the limit learned from its history, a continuous stamp missing its " +
                "scheduled runs, or a scheduled run which never reported. Posted once per build and validation " +
                "stamp, again only after a newer run or start of the stamp on the build, and only for a " +
                "validation which became stuck within the last 24 hours.",
        context = eventContext(
            eventProject("Project of the build"),
            eventBranch("Branch of the build"),
            eventBuild("Build expected to get the validation"),
            eventValidationStamp("Validation stamp of the stuck validation"),
            eventValue(EVENT_REASON, "Why the validation is stuck, in plain words"),
            eventValue(EVENT_STUCK_REASON, "Why the validation is stuck: LIMIT, MISSED_SCHEDULED_RUNS or SCHEDULED_RUN_MISSED"),
            eventValue(EVENT_ELAPSED_MINUTES, "Minutes since the creation of the build, or since the start of the validation"),
            eventValue(EVENT_LIMIT_MINUTES, "Limit in minutes, when there is one"),
            eventValue(EVENT_LIMIT_FROM, "Which rule gave the limit: START, BUILD or TIMEOUT, when known"),
            eventValue(EVENT_STUCK_SINCE, "When the validation became stuck, in UTC"),
        ),
    )

    /**
     * Event for a stuck validation.
     *
     * @param build Build expected to get the validation
     * @param validationStamp Validation stamp of the validation
     * @param expectation Stuck validation
     */
    fun validationStuck(build: Build, validationStamp: ValidationStamp, expectation: ValidationExpectation): Event =
        Event.of(VALIDATION_STUCK)
            .withBuild(build)
            .with(validationStamp)
            .with(EVENT_REASON, ValidationStuckAlerts.reason(expectation))
            .with(EVENT_STUCK_REASON, expectation.stuckReason?.name)
            .with(EVENT_ELAPSED_MINUTES, expectation.elapsedMinutes.toString())
            .with(EVENT_LIMIT_MINUTES, expectation.limitMinutes?.toString())
            .with(EVENT_LIMIT_FROM, expectation.limitFrom?.name)
            .with(EVENT_STUCK_SINCE, expectation.stuckSince?.let { Time.store(it) })
            .build()
}
