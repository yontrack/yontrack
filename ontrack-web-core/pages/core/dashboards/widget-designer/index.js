import {useRouter} from "next/router";
import WidgetDesignerView from "@components/dashboards/designer/WidgetDesignerView";

/**
 * The widget designer opened on nothing: it creates the draft of a new definition.
 */
export default function NewWidgetDesignerPage() {
    const router = useRouter()
    // The query tells where to go back to: nothing is created before it is known
    if (!router.isReady) return null
    return <WidgetDesignerView dashboard={router.query.dashboard}/>
}
