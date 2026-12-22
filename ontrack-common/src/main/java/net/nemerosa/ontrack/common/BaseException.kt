package net.nemerosa.ontrack.common

abstract class BaseException : RuntimeException {

    constructor(message: String?) : super(message)

    constructor(pattern: String, vararg parameters: Any?) : super(format(pattern, *parameters))

    constructor(ex: Exception?, message: String?) : super(message, ex)

    constructor(ex: Exception?, pattern: String, vararg parameters: Any?) : super(format(pattern, *parameters), ex)

    companion object {

        /**
         * Formats a message.
         *
         * When no parameter is given, the pattern *is* the message and is returned as-is. Running it
         * through [String.format] anyway would break on any `%` it contains -
         * a URL-encoded path like `/projects/nemerosa%2Fyontrack/` throws an
         * [java.util.UnknownFormatConversionException], and when the message is being built to wrap
         * another error, that error is then lost entirely.
         *
         * @param pattern    Message, or format pattern when parameters are given
         * @param parameters Format parameters, possibly none
         * @return Formatted message
         */
        fun format(pattern: String, vararg parameters: Any?): String =
            if (parameters.isEmpty()) {
                pattern
            } else {
                String.format(pattern, *parameters)
            }
    }
}
