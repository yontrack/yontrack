"use client"

import {useMutation} from "@components/services/GraphQL";
import {
    approveAgentActionMutation,
    rejectAgentActionMutation
} from "@components/extension/ai/actions/agentActionsGraphQL";
import {fireAgentActionsChanged} from "@components/extension/ai/actions/agentActionsEvents";

/**
 * Approving or rejecting a pending agent action (#2305), for the desktop page and the mobile screen.
 *
 * @param onDecided Called once the action is decided
 * @return `{approve(id), reject(id), loading, error}`
 */
export default function useAgentActionDecision({onDecided}) {
    const done = () => {
        fireAgentActionsChanged()
        if (onDecided) onDecided()
    }
    const approval = useMutation(approveAgentActionMutation, {
        userNodeName: 'approveAgentAction',
        onSuccess: done,
    })
    const rejection = useMutation(rejectAgentActionMutation, {
        userNodeName: 'rejectAgentAction',
        onSuccess: done,
    })
    return {
        approve: (id) => approval.mutate({id}),
        reject: (id) => rejection.mutate({id}),
        loading: approval.loading || rejection.loading,
        error: approval.error || rejection.error,
    }
}
