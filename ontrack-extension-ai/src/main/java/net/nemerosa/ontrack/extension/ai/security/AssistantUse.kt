package net.nemerosa.ontrack.extension.ai.security

import net.nemerosa.ontrack.model.security.GlobalFunction

/**
 * Using the AI assistant: every turn calls a model, and costs money.
 *
 * Held by the administrators, and by the accounts and groups given the
 * [AI assistant user][AIRoleContributor.AI_ASSISTANT_USER] role. Granted to nobody else by default,
 * and no setting grants it to everyone: the assistant is opt-in.
 *
 * Never granted to an agent nor to a read-only token: both policies are allowlists which leave it
 * out, and list it among their denied functions.
 */
interface AssistantUse : GlobalFunction
