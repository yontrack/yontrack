package net.nemerosa.ontrack.extension.ai.agent

/**
 * A way an agent reaches the tools of Yontrack, each with its own [write mode][AgentWriteMode]
 * (ADR 0026): the MCP server now, an in-app chat later.
 */
enum class AgentChannel {
    /** The MCP server of Yontrack, `POST /mcp` */
    MCP,
}

/**
 * What an account may do through a [channel][AgentChannel] (ADR 0026), from the most to the least
 * restrictive - the order of the constants is the order of the modes.
 *
 * An administrator sets a ceiling per channel; a user - or the owner of an agent - chooses within it.
 * A mode never widens what the account may do: the writes run with its own permissions, and an
 * agent's are bounded by the agent policy.
 *
 * @property label Name of the mode, for the messages
 */
enum class AgentWriteMode(val label: String) {

    /** No write: only the read tools. The default. */
    READ_ONLY("read-only"),

    /**
     * Each write waits for the approval of a human. Accepted and stored, but it behaves as
     * [READ_ONLY] until the confirm mode is implemented, in its own issue: its write tools are not
     * listed, and a write is refused.
     */
    CONFIRM("confirm"),

    /** The writes run at once, each recorded as an agent action. */
    AUTO("auto");

    /**
     * Whether the write tools are offered and run in this mode. Only [AUTO] for now: the
     * [CONFIRM] mode comes with its own issue.
     */
    val writes: Boolean get() = this == AUTO

    companion object {

        /**
         * Effective mode of an account on a channel: the lowest of the [ceiling] and of the
         * [account] mode - [READ_ONLY] when the account has none - and always [READ_ONLY] for a
         * read-only caller (a read-only token, or a call narrowed to read-only), whatever is stored.
         */
        fun effective(ceiling: AgentWriteMode, account: AgentWriteMode?, readOnly: Boolean): AgentWriteMode =
            if (readOnly) {
                READ_ONLY
            } else {
                minOf(ceiling, account ?: READ_ONLY)
            }
    }
}
