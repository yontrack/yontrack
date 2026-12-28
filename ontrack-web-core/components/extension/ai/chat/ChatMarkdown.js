import Link from "next/link";
import ReactMarkdown from "react-markdown";
import remarkGfm from "remark-gfm";
import {linkTarget} from "@components/extension/ai/chat/chatModel";

const origin = () => typeof window !== 'undefined' ? window.location.origin : undefined

/**
 * A link of a reply: a page of Yontrack opens in the app, an `https:` URL elsewhere in a new tab,
 * anything else is its text only.
 */
function ChatLink({href, children}) {
    const target = linkTarget(href, origin())
    if (target?.internal) {
        return <Link href={target.internal} data-testid="ai-chat-link">{children}</Link>
    } else if (target?.external) {
        return <a href={target.external} target="_blank" rel="noopener noreferrer nofollow" data-testid="ai-chat-link">{children}</a>
    } else {
        return <span>{children}</span>
    }
}

const components = {
    a: ChatLink,
    table: ({children}) => (
        <div className="ot-ai-chat-table">
            <table>{children}</table>
        </div>
    ),
    // Never an image fetched from wherever the reply points
    img: ({alt}) => <span>{alt}</span>,
}

/**
 * A reply of the chat, in Markdown with the GitHub extensions - tables, lists, code. Raw HTML is
 * never rendered (`skipHtml`), and the links go through `ChatLink`.
 */
export default function ChatMarkdown({text}) {
    return (
        <div className="ot-ai-chat-markdown" data-testid="ai-chat-markdown">
            <ReactMarkdown
                remarkPlugins={[remarkGfm]}
                skipHtml={true}
                // The checks of the links are ChatLink's
                urlTransform={(url) => url}
                components={components}
            >
                {text}
            </ReactMarkdown>
        </div>
    )
}
