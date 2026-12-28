package net.nemerosa.ontrack.extension.ai.session

/**
 * Title of a session, for a list of conversations (#2309): its first message, its blanks collapsed,
 * cut to [MAX_LENGTH] characters.
 */
object AIAssistantSessionTitle {

    /** Maximum length of a title, the marker of a cut left out */
    const val MAX_LENGTH = 80

    /**
     * Title of a session from its first message.
     *
     * @param firstMessage First message of the user, if any
     * @return The title, null when there is no message yet
     */
    fun of(firstMessage: String?): String? {
        val text = firstMessage?.trim()?.replace(BLANKS, " ")?.takeIf { it.isNotEmpty() } ?: return null
        return if (text.length > MAX_LENGTH) {
            // Never half of a surrogate pair
            val end = if (Character.isHighSurrogate(text[MAX_LENGTH - 1])) MAX_LENGTH - 1 else MAX_LENGTH
            text.take(end).trimEnd() + "…"
        } else {
            text
        }
    }

    private val BLANKS = Regex("\\s+")
}
