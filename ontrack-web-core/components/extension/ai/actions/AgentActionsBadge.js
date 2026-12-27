"use client"

import {useEffect, useState} from "react";
import Link from "next/link";
import {Badge} from "antd";
import {FaRobot} from "react-icons/fa";
import {useQuery} from "@components/services/GraphQL";
import {agentActionsSummaryQuery} from "@components/extension/ai/actions/agentActionsGraphQL";
import {badgeCount} from "@components/extension/ai/actions/agentActionsModel";
import {AGENT_ACTIONS_CHANGED} from "@components/extension/ai/actions/agentActionsEvents";

/** How often the badge counts again, in milliseconds */
const REFRESH_INTERVAL = 30000

/**
 * The count of the pending agent actions of the current user (#2305), linking to their page. Hidden
 * when nothing is pending, or when no agent channel - the MCP server - is available.
 *
 * In both UIs: the top bar of the desktop one, the header of the mobile one, each giving the page
 * to link to.
 *
 * @param href Page of the agent actions
 * @param className Class of the link
 */
export default function AgentActionsBadge({href, className}) {
    const [refresh, setRefresh] = useState(0)

    useEffect(() => {
        const again = () => setRefresh(count => count + 1)
        const timer = setInterval(again, REFRESH_INTERVAL)
        window.addEventListener(AGENT_ACTIONS_CHANGED, again)
        return () => {
            clearInterval(timer)
            window.removeEventListener(AGENT_ACTIONS_CHANGED, again)
        }
    }, [])

    const {data: summary} = useQuery(agentActionsSummaryQuery, {
        deps: [refresh],
        dataFn: data => data.agentActionsSummary,
    })

    const count = badgeCount(summary)
    if (count <= 0) return null

    const label = count === 1 ? '1 agent action waiting for your approval' : `${count} agent actions waiting for your approval`
    return (
        <Link href={href} className={className} data-testid="agent-actions-badge" aria-label={label} title={label}>
            <Badge count={count} size="small" data-testid="agent-actions-badge-count">
                <FaRobot style={{color: 'var(--ot-header-fg)', fontSize: '1.2em'}} aria-hidden="true"/>
            </Badge>
        </Link>
    )
}
