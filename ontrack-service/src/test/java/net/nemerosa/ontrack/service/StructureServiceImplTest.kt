package net.nemerosa.ontrack.service

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.nemerosa.ontrack.model.events.EventPostService
import net.nemerosa.ontrack.model.security.AgentEvidenceCheck
import net.nemerosa.ontrack.model.security.PromotionLevelAgentAdmission
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.CascadeDeletionListener
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.NameDescription.Companion.nd
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.structure.PromotionLevel
import net.nemerosa.ontrack.model.structure.PromotionRun
import net.nemerosa.ontrack.model.structure.Signature
import net.nemerosa.ontrack.repository.StructureRepository
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.support.StaticListableBeanFactory
import java.time.LocalDateTime
import kotlin.test.assertNotNull

class StructureServiceImplTest {

    private lateinit var service: StructureServiceImpl
    private lateinit var structureRepository: StructureRepository
    private lateinit var copper: PromotionLevel
    private lateinit var build: Build

    @BeforeEach
    fun before() {
        // Relaxed mocks, as the Mockito ones of the Java version, with no current user nor actor (hence no agent)
        val securityService = mockk<SecurityService>(relaxed = true) {
            every { currentUser } returns null
            every { currentActor } returns null
        }
        structureRepository = mockk(relaxed = true)
        val eventPostService = mockk<EventPostService>(relaxed = true)
        service = StructureServiceImpl(
            securityService,
            eventPostService,
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            structureRepository,
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            StaticListableBeanFactory().getBeanProvider(CascadeDeletionListener::class.java),
            StaticListableBeanFactory().getBeanProvider(PromotionLevelAgentAdmission::class.java),
            StaticListableBeanFactory().getBeanProvider(AgentEvidenceCheck::class.java),
        )
        // Model
        val project = Project.of(nd("P", "Project")).withId(ID.of(1))
        val branch = Branch.of(project, nd("B", "Branch")).withId(ID.of(1))
        copper = PromotionLevel.of(branch, nd("COPPER", "")).withId(ID.of(1))
        build = Build.of(branch, nd("1", "Build 1"), Signature.of("test")).withId(ID.of(1))
    }

    @Test
    fun newPromotionRun_with_date() {
        val promotionRunToCreate = PromotionRun.of(
            build,
            copper,
            Signature.of("test").withTime(LocalDateTime.of(2014, 9, 13, 18, 24)),
            "",
        )
        every { structureRepository.newPromotionRun(promotionRunToCreate) } returns promotionRunToCreate.withId(ID.of(1))
        service.newPromotionRun(promotionRunToCreate)
        verify(exactly = 1) {
            structureRepository.newPromotionRun(promotionRunToCreate)
        }
    }

    @Test
    fun newPromotionRun_with_no_date() {
        val ref = slot<PromotionRun>()
        every { structureRepository.newPromotionRun(capture(ref)) } answers { ref.captured }
        service.newPromotionRun(
            PromotionRun.of(
                build,
                copper,
                Signature.of("test").withTime(null),
                "",
            )
        )
        // Checks the signature's time
        assertNotNull(ref.captured.signature.time)
    }
}
