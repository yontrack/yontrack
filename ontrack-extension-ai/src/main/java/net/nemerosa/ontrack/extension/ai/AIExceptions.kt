package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.model.exceptions.InputException

/**
 * The assistant is not enabled on this instance.
 */
class AIDisabledException : InputException(
    "The AI assistant is not enabled (${AIConfigProperties.ENABLED})."
)

/**
 * The model asked for is not one of the allowed ones.
 */
class AIModelNotAllowedException(model: String) : InputException(
    "The model `$model` is not one of the models allowed for the AI assistant (${AIConfigProperties.MODELS})."
)
