package net.nemerosa.ontrack.test

import net.nemerosa.ontrack.json.ObjectMapperFactory
import org.apache.commons.io.IOUtils
import org.apache.commons.lang3.Validate
import org.junit.jupiter.api.Assertions.assertEquals
import tools.jackson.core.TreeNode
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.io.IOException
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.util.*
import java.util.concurrent.atomic.AtomicLong

object TestUtils {

    private val mapper: ObjectMapper = ObjectMapperFactory.create()
    private val counter = AtomicLong()

    fun range(from: Int, to: Int): List<Int> {
        Validate.isTrue(to >= from, "'to' value must be greater or equal to the 'from' value.")
        return (from..to).toList()
    }

    fun uid(prefix: String): String =
        prefix + SimpleDateFormat("mmssSSS").format(Date()) + counter.incrementAndGet()

    @JvmStatic
    fun assertJsonWrite(expectedJson: JsonNode?, objectToWrite: Any?) {
        assertEquals(
            expectedJson,
            mapper.valueToTree<JsonNode>(objectToWrite)
        )
    }

    fun assertJsonWrite(expectedJson: JsonNode?, objectToWrite: Any?, viewClass: Class<*>) {
        assertJsonWrite(
            mapper,
            expectedJson,
            objectToWrite,
            viewClass
        )
    }

    fun assertJsonWrite(mapper: ObjectMapper, expectedJson: JsonNode?, objectToWrite: Any?, viewClass: Class<*>) {
        assertEquals(
            mapper.writeValueAsString(expectedJson),
            mapper.writerWithView(viewClass).writeValueAsString(objectToWrite)
        )
    }

    fun <T> assertJsonRead(expectedResult: T, jsonToRead: JsonNode, type: Class<out T>) {
        assertEquals(
            expectedResult,
            mapper.treeToValue(jsonToRead, type)
        )
    }

    fun assertJsonEquals(o1: TreeNode?, o2: TreeNode?) {
        assertEquals(
            o1,
            o2
        )
    }

    fun dateTime(): LocalDateTime = LocalDateTime.of(2014, 5, 13, 20, 11)

    fun dateTimeJson(): String = "2014-05-13T20:11:00Z"

    @Throws(IOException::class)
    fun resourceBytes(path: String): ByteArray =
        IOUtils.toByteArray(TestUtils::class.java.getResource(path))

    @Throws(IOException::class)
    fun resourceString(path: String): String = String(resourceBytes(path), Charsets.UTF_8)

    @JvmStatic
    @Throws(IOException::class)
    fun resourceJson(path: String): JsonNode = mapper.readTree(resourceBytes(path))

}
