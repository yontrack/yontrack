import {useState} from "react";

/**
 * For a popover whose content needs data: the data is loaded when the popover is first asked for
 * - hovered, focused - and the popover shows only once it has arrived, at its final size (#2190).
 *
 * Shown at once, such a popover had a spinner, then grew when its content arrived - and, placed
 * above its trigger, jumped up by as much. Once loaded, it shows immediately the next times.
 *
 * The popover keeps opening and closing on its own: until its content is there, it is only kept
 * invisible. Holding it closed through `open` instead does not work, because antd tells nothing of
 * the pointer leaving a popover it thinks closed - one left while loading would open afterwards.
 *
 * ```js
 * const popover = useLoadedPopover()
 * const {data, finished} = useQuery(query, {condition: popover.requested, ...})
 * <Popover {...popover.props(finished)} content={<Content data={data}/>}>
 * ```
 *
 * @return `requested` - whether the popover has been asked for at least once, the condition of the
 *   queries of its content; `props(loaded)` - the props of the antd `Popover`, given whether its
 *   content has been loaded
 */
export const useLoadedPopover = () => {
    const [requested, setRequested] = useState(false)
    return {
        requested,
        props: (loaded) => ({
            onOpenChange: (open) => {
                if (open) setRequested(true)
            },
            styles: loaded ? undefined : {root: {visibility: 'hidden'}},
        }),
    }
}
