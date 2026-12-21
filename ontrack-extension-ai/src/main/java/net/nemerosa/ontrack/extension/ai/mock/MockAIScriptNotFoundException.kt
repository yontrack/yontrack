package net.nemerosa.ontrack.extension.ai.mock

import net.nemerosa.ontrack.common.BaseException

/**
 * The mock provider has named scripts, and the conversation names none of them.
 */
class MockAIScriptNotFoundException private constructor(message: String) : BaseException(message) {
    companion object {
        fun noMarker(names: Collection<String>) = MockAIScriptNotFoundException(
            "The first message of the conversation names no mock AI script: start it with [mock:<name>], " +
                    "<name> being one of ${names.sorted().joinToString(", ")}."
        )

        fun unknown(name: String, names: Collection<String>) = MockAIScriptNotFoundException(
            "There is no mock AI script named $name: the scripts are ${names.sorted().joinToString(", ")}."
        )
    }
}
