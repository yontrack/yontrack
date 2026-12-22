package net.nemerosa.ontrack.boot.ui

import net.nemerosa.ontrack.common.Document
import net.nemerosa.ontrack.ui.support.UIUtils
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletResponse
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UIUtilsTest {

    @Test
    fun imageCacheControl() {
        val response = MockHttpServletResponse()
        UIUtils.setupDefaultImageCache(response, Document("image/png", ByteArray(10))) // Content does not matter
        val header = response.getHeader("Cache-Control")
        assertEquals("max-age=86400, public", header)
    }

    @Test
    fun imageConfigurableCacheControl() {
        val response = MockHttpServletResponse()
        UIUtils.setupImageCache(response, Document("image/png", ByteArray(10)), 2) // Content does not matter
        val header = response.getHeader("Cache-Control")
        assertEquals("max-age=172800, public", header)
    }

    @Test
    fun empyImageNoCacheControl() {
        val response = MockHttpServletResponse()
        UIUtils.setupDefaultImageCache(response, Document.EMPTY)
        val header = response.getHeader("Cache-Control")
        assertNull(header)
    }

}
