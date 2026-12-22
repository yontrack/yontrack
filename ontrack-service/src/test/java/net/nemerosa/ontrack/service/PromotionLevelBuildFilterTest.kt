package net.nemerosa.ontrack.service

import io.mockk.mockk
import net.nemerosa.ontrack.model.structure.StructureService
import net.nemerosa.ontrack.repository.StructureRepository
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class PromotionLevelBuildFilterTest {

    @Test
    fun name() {
        assertEquals(
            "Last per promotion level",
            PromotionLevelBuildFilterProvider(
                mockk<StructureService>(),
                mockk<StructureRepository>(),
            ).name
        )
    }

}
