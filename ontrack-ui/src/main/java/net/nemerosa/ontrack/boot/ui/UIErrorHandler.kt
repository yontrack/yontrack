package net.nemerosa.ontrack.boot.ui

import jakarta.servlet.http.HttpServletRequest
import net.nemerosa.ontrack.model.exceptions.InputException
import net.nemerosa.ontrack.model.exceptions.NotFoundException
import net.nemerosa.ontrack.model.security.AgentPolicyException
import net.nemerosa.ontrack.model.security.ReadOnlyTokenException
import org.apache.commons.lang3.StringUtils
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.context.MessageSource
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.AccessDeniedException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseBody
import org.springframework.web.bind.annotation.RestController
import java.util.*

@ControllerAdvice(annotations = [RestController::class])
class UIErrorHandler(
    private val messageSource: MessageSource,
) {

    private val logger: Logger = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(NotFoundException::class)
    @ResponseBody
    fun onInputException(ex: NotFoundException): ResponseEntity<UIErrorMessage> {
        // Returns a message to display to the user
        val message = ex.message
        // OK
        return getMessageResponse(HttpStatus.NOT_FOUND, message)
    }

    @ExceptionHandler(InputException::class)
    @ResponseBody
    fun onInputException(ex: InputException): ResponseEntity<UIErrorMessage> {
        // Returns a message to display to the user
        val message = ex.message
        // OK
        return getMessageResponse(HttpStatus.BAD_REQUEST, message)
    }

    @ExceptionHandler(MethodArgumentNotValidException::class)
    @ResponseBody
    fun onValidationException(ex: MethodArgumentNotValidException): ResponseEntity<UIErrorMessage> {
        // Field errors to messages
        val messages = ex.bindingResult.fieldErrors.map { fieldError ->
            val defaultMessage = fieldError.defaultMessage
            if (StringUtils.isNotBlank(defaultMessage)) {
                defaultMessage
            } else {
                messageSource.getMessage(fieldError, Locale.ENGLISH)
            }
        }
        // Returned message
        val message = if (messages.size > 1) {
            messages.joinToString("") { "* $it\n" }
        } else {
            messages[0]
        }
        // OK
        return getMessageResponse(
            HttpStatus.BAD_REQUEST,
            message
        )
    }

    /**
     * A refusal by the agent policy says why: an agent which only gets "Not authorized." retries.
     */
    @ExceptionHandler(AgentPolicyException::class)
    @ResponseBody
    fun onAgentPolicyException(ex: AgentPolicyException): ResponseEntity<UIErrorMessage> =
        getMessageResponse(HttpStatus.FORBIDDEN, ex.message)

    /**
     * A refusal to a read-only token says why, as a refusal by the agent policy does.
     */
    @ExceptionHandler(ReadOnlyTokenException::class)
    @ResponseBody
    fun onReadOnlyTokenException(ex: ReadOnlyTokenException): ResponseEntity<UIErrorMessage> =
        getMessageResponse(HttpStatus.FORBIDDEN, ex.message)

    @ExceptionHandler(AccessDeniedException::class)
    @ResponseBody
    fun onAccessDeniedException(): ResponseEntity<UIErrorMessage> {
        // Logs the error?
        // Returns a 403 error
        return getMessageResponse(HttpStatus.FORBIDDEN, "Not authorized.")
    }

    @ExceptionHandler(Exception::class)
    @ResponseBody
    fun onAnyException(request: HttpServletRequest, ex: Exception): ResponseEntity<UIErrorMessage> {
        // Not for access denied
        if (ex is AccessDeniedException) {
            throw ex
        }
        // Returns a message to display to the user
        val message = "An error has occurred."
        // Logs the error in the application
        logger.error(
            String.format(
                "Error when calling the API: %s",
                request.servletPath
            ),
            ex
        )
        // OK
        return getMessageResponse(HttpStatus.INTERNAL_SERVER_ERROR, message)
    }

    /**
     * @param message Message to return. A `null` one (an exception without any) is returned as an
     * empty message.
     */
    protected fun getMessageResponse(status: HttpStatus, message: String?): ResponseEntity<UIErrorMessage> {
        // OK
        return ResponseEntity(UIErrorMessage(status.value(), message ?: ""), status)
    }
}
