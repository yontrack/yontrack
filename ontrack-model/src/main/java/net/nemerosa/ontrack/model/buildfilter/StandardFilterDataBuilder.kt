package net.nemerosa.ontrack.model.buildfilter

import java.time.LocalDate

interface StandardFilterDataBuilder<T : StandardFilterDataBuilder<T>> {

    fun withSincePromotionLevel(sincePromotionLevel: String?): T

    fun withWithPromotionLevel(withPromotionLevel: String?): T

    fun withAfterDate(afterDate: LocalDate?): T

    fun withBeforeDate(beforeDate: LocalDate?): T

    fun withSinceValidationStamp(sinceValidationStamp: String?): T

    fun withSinceValidationStampStatus(sinceValidationStampStatus: String?): T

    fun withWithValidationStamp(withValidationStamp: String?): T

    fun withWithValidationStampStatus(withValidationStampStatus: String?): T

    fun withWithProperty(withProperty: String?): T

    fun withWithPropertyValue(withPropertyValue: String?): T

    fun withSinceProperty(sinceProperty: String?): T

    fun withSincePropertyValue(sincePropertyValue: String?): T

    fun withLinkedFrom(linkedFrom: String?): T

    fun withLinkedFromPromotion(linkedFromPromotion: String?): T

    fun withLinkedTo(linkedTo: String?): T

    fun withLinkedToPromotion(linkedToPromotion: String?): T

    fun withWithDisplayName(withDisplayName: String?): T

    /**
     * Whether the build was assisted: `YES`, `NO` or `UNKNOWN` (#2036).
     */
    fun withAssisted(assisted: String?): T

    /**
     * Actor who created the build: `HUMAN`, `AGENT` or the identifier of one agent,
     * `<slug>[agent]` (#2036).
     */
    fun withActor(actor: String?): T

}
