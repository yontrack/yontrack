package net.nemerosa.ontrack.service

import io.mockk.mockk
import net.nemerosa.ontrack.model.buildfilter.BuildFilterService
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.structure.BuildDisplayNameService
import net.nemerosa.ontrack.model.structure.PropertyService
import net.nemerosa.ontrack.model.structure.StandardBuildFilterData
import net.nemerosa.ontrack.model.structure.StructureService
import net.nemerosa.ontrack.repository.BuildFilterRepository
import net.nemerosa.ontrack.repository.CoreBuildFilterRepository
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class BuildFilterServiceImplTest {

    private lateinit var service: BuildFilterService

    @BeforeEach
    fun before() {
        val buildFilterRepository = mockk<BuildFilterRepository>()
        val structureService = mockk<StructureService>()
        val securityService = mockk<SecurityService>()
        service = BuildFilterServiceImpl(
            listOf(
                StandardBuildFilterProvider(
                    structureService,
                    mockk<PropertyService>(),
                    mockk<CoreBuildFilterRepository>(),
                    mockk<BuildDisplayNameService>(),
                )
            ),
            buildFilterRepository,
            structureService,
            securityService,
        )
    }

    @Test
    fun standardFilter() {
        val providerData = service.standardFilterProviderData(20)
            .withWithPromotionLevel("BRONZE")
            .withWithProperty("my.property.MyPropertyType")
            .withWithPropertyValue("Value")
            .build()
        val std = assertIs<StandardBuildFilterData>(providerData.data)
        assertEquals(20, std.count)
        assertEquals("BRONZE", std.withPromotionLevel)
        assertEquals("my.property.MyPropertyType", std.withProperty)
        assertEquals("Value", std.withPropertyValue)
    }

}
