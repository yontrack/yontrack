package net.nemerosa.ontrack.extension.ai.agent

/**
 * A way an agent reaches the tools of Yontrack, each with its own [write mode][AgentWriteMode]
 * (ADR 0026): the MCP server, and the chat of the UI (#2311).
 *
 * @property agents Whether agents use the channel - and so whether the owner of an agent sets a mode
 * for it
 */
enum class AgentChannel(val agents: Boolean) {
    /** The MCP server of Yontrack, `POST /mcp` */
    MCP(agents = true),

    /**
     * The AI chat of the UI (#2311): a person, never an agent - an agent does not use the assistant.
     * Its own mode, independent of the MCP one: a user may write at once in its MCP client and confirm
     * each change in the UI.
     */
    CHAT(agents = false),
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
     * Each write waits for the approval of a human (#2305): the write tools are listed, a call is
     * recorded as a pending agent action, and Yontrack runs it once its owner approves it.
     */
    CONFIRM("confirm"),

    /** The writes run at once, each recorded as an agent action. */
    AUTO("auto");

    /**
     * Whether the write tools are offered in this mode: [CONFIRM] and [AUTO]. In [CONFIRM], a write
     * waits for an approval; in [AUTO], it runs at once.
     */
    val writes: Boolean get() = this != READ_ONLY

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
