import ItemList from "@components/common/ItemList";
import {ViewBlocks} from "@components/dashboards/view/ViewBlocks";
import {useViewScope, ViewItem} from "@components/dashboards/view/ViewScope";
import Toned, {resolveTone} from "@components/dashboards/view/tones";

/**
 * `List` block: one line per item of an array, each item being the current item of the blocks of
 * the line - and of its tone.
 */
export default function ListBlock({options, rawOptions}) {
    const {items, content} = options
    const scope = useViewScope()
    const list = Array.isArray(items) ? items : []
    return (
        <ItemList size="small">
            {
                list.map((item, index) =>
                    <ItemList.Item key={index}>
                        <div style={{flex: 1, minWidth: 0}}>
                            <ViewItem value={item}>
                                {/* The tone of a line is read in the line */}
                                <Toned block tone={resolveTone(rawOptions?.tone, {...scope, item})}>
                                    <ViewBlocks blocks={content}/>
                                </Toned>
                            </ViewItem>
                        </div>
                    </ItemList.Item>
                )
            }
        </ItemList>
    )
}
