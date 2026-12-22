package net.nemerosa.ontrack.common

import org.apache.commons.io.IOUtils
import org.apache.commons.lang3.StringUtils
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.io.UncheckedIOException
import java.nio.charset.Charset
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

object Utils {

    private val LOGGER: Logger = LoggerFactory.getLogger(Utils::class.java)

    /**
     * Exception safe regex match (to protect against malformed expressions)
     */
    fun safeRegexMatch(pattern: String?, value: String?): Boolean =
        if (StringUtils.isNotBlank(pattern)) {
            if (value == null) {
                false
            } else {
                try {
                    Pattern.matches(pattern, value)
                } catch (_: PatternSyntaxException) {
                    false
                }
            }
        } else {
            false
        }

    /**
     * Splits a text in several lines.
     *
     * @param text Text to split
     * @return Lines. This can be empty but not null.
     */
    fun asList(text: String?): List<String> =
        if (StringUtils.isBlank(text)) {
            emptyList()
        } else {
            try {
                IOUtils.readLines(StringReader(text))
            } catch (e: UncheckedIOException) {
                throw RuntimeException("Cannot get lines", e)
            }
        }

    /**
     * Runs a command in the `wd` directory and returns its output. In case of error (exit
     * code different than 0), an exception is thrown.
     *
     * @param wd   Directory where to execute the command
     * @param cmd  Command to execute
     * @param args Command parameters
     * @return Output of the command
     */
    fun run(wd: File, cmd: String, vararg args: String): String {
        // Complete list of arguments
        val list = mutableListOf(cmd)
        list.addAll(args)
        try {
            LOGGER.trace("RUN WITH {}", list)
            // Builds a process
            val process = ProcessBuilder(list).directory(wd).start()
            // Running the process and waiting for its completion
            val exit = process.waitFor()
            LOGGER.trace("RUN EXIT {}", exit)
            // In case of error
            if (exit != 0) {
                val error = IOUtils.toString(process.errorStream, Charset.defaultCharset())
                LOGGER.trace("RUN ERROR {}", error)
                throw ProcessExitException(exit, error)
            } else {
                val output = IOUtils.toString(process.inputStream, Charset.defaultCharset())
                LOGGER.trace("RUN OUT   {}", output)
                return output
            }
        } catch (ex: IOException) {
            throw ProcessRunException("Error while executing " + cmd + " command: " + ex.message)
        } catch (ex: InterruptedException) {
            throw ProcessRunException("Error while executing " + cmd + " command: " + ex.message)
        }
    }

    /**
     * Writes some bytes in Hexadecimal format
     *
     * @param bytes Bytes to format
     * @return Hex string
     */
    fun toHexString(bytes: ByteArray): String = toHexString(bytes, 0, bytes.size)

    /**
     * Writes some bytes in Hexadecimal format
     *
     * @param bytes Bytes to format
     * @param start Start position for the conversion
     * @param len   Number of bytes to convert
     * @return Hex string
     */
    fun toHexString(bytes: ByteArray, start: Int, len: Int): String {
        val buf = StringBuilder()
        for (i in 0 until len) {
            val b = bytes[start + i].toInt() and 0xFF
            if (b < 16) buf.append('0')
            buf.append(Integer.toHexString(b))
        }
        return buf.toString()
    }

    /**
     * UTF-8 bytes as String
     */
    fun toString(bytes: ByteArray): String = String(bytes, Charsets.UTF_8)
}
