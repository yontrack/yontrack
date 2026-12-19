import ItemList from "@components/common/ItemList";
import {ViewBlocks} from "@components/dashboards/view/ViewBlocks";
import {ViewItem} from "@components/dashboards/view/ViewScope";

/**
 * `List` block: one line per item of an array, each item being the current item of the blocks of
 * the line.
 */
export default function ListBlock({options}) {
    const {items, content} = options
    const list = Array.isArray(items) ? items : []
    return (
        <ItemList size="small">
            {
                list.map((item, index) =>
                    <ItemList.Item key={index}>
                        <div style={{flex: 1, minWidth: 0}}>
                            <ViewItem value={item}>
                                <ViewBlocks blocks={content}/>
                            </ViewItem>
                        </div>
                    </ItemList.Item>
                )
            }
        </ItemList>
    )
}
