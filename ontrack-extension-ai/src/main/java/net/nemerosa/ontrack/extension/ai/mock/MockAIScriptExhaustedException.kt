package net.nemerosa.ontrack.extension.ai.mock

import net.nemerosa.ontrack.common.BaseException

/**
 * The conversation is longer than the script of the mock provider.
 */
class MockAIScriptExhaustedException(count: Int, index: Int) : BaseException(
    "The mock AI script has $count ${if (count == 1) "reply" else "replies"}, " +
            "and the conversation asks for reply #${index + 1}."
)
