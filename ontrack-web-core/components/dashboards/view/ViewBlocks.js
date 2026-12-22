import {Suspense} from "react";
import {Flex, Spin} from "antd";
import {ErrorBoundary} from "react-error-boundary";
import {resolveBinding, resolveOptions} from "@components/dashboards/view/bindings";
import {blockComponent} from "@components/dashboards/view/blockComponents";
import {useViewScope, ViewItem} from "@components/dashboards/view/ViewScope";
import UnknownBlock from "@components/dashboards/view/UnknownBlock";
import BlockError from "@components/dashboards/view/BlockError";

/**
 * Resolves the options of the block in the current scope, and hands them over to its component.
 * It is rendered inside the error boundary of the block.
 *
 * The component also gets the options as they are written, `rawOptions`, for an option it reads
 * item by item - the tone of the cells of a column, read in each row.
 */
function ResolvedBlock({Component, block}) {
    const scope = useViewScope()
    return <Component options={resolveOptions(block.options, scope)} rawOptions={block.options ?? {}}/>
}

function BlockInstance({block}) {
    const scope = useViewScope()
    const Component = blockComponent(block.type)
    if (!Component) {
        return <UnknownBlock type={block.type}/>
    }
    return (
        <ErrorBoundary
            fallbackRender={() => <BlockError type={block.type}/>}
            onError={(error) => console.error(`Error in the block ${block.type}`, error)}
            // A failed block is tried again when what it displays changes
            resetKeys={[block, scope.data, scope.item]}
        >
            <Suspense fallback={<Spin size="small"/>}>
                <ResolvedBlock Component={Component} block={block}/>
            </Suspense>
        </ErrorBoundary>
    )
}

/**
 * One block of a view, in the current scope: once, or once per item of its `repeat`.
 *
 * A block which holds another one in an option - the cell of a table - renders it with this.
 */
export function ViewBlock({block}) {
    const scope = useViewScope()
    if (block === null || typeof block !== 'object' || Array.isArray(block)) {
        return <UnknownBlock type={undefined}/>
    }
    if (block.repeat === undefined) {
        return <BlockInstance block={block}/>
    }
    const items = resolveBinding(block.repeat, scope)
    // Nothing to repeat over: nothing is displayed, and this is not an error
    if (!Array.isArray(items)) return null
    return items.map((item, index) =>
        <ViewItem key={index} value={item}>
            <BlockInstance block={block}/>
        </ViewItem>
    )
}

/**
 * A list of blocks, in their order and in the current scope.
 *
 * A block which holds a list of blocks in an option - the content of the items of a list - renders
 * it with this.
 */
export function ViewBlocks({blocks}) {
    if (!Array.isArray(blocks)) return null
    return (
        <Flex vertical gap="small">
            {
                blocks.map((block, index) => <ViewBlock key={index} block={block}/>)
            }
        </Flex>
    )
}
