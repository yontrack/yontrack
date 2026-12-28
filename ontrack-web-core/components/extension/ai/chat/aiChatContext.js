import {createContext, useContext} from "react";
import {gql} from "graphql-request";
import {useQuery} from "@components/services/GraphQL";

/**
 * Opening of the AI chat (#2309) from anywhere in the desktop UI - apart from its drawer, so that
 * what opens it does not load the chat itself.
 */
export const AIChatContext = createContext({
    available: false,
    openChat: () => {
    },
})

export const useAIChat = () => useContext(AIChatContext)

const availabilityQuery = gql`
    query AIChatAvailability {
        aiAssistant {
            available
        }
    }
`

/**
 * Whether the chat is available to the current user: the assistant is enabled, licensed, and the
 * user holds `AssistantUse` - never for an agent nor a read-only token.
 */
export const useAIChatAvailability = () => {
    const {data} = useQuery(availabilityQuery, {dataFn: data => data?.aiAssistant?.available === true})
    return data === true
}
