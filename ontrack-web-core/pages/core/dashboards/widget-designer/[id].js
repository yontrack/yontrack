import {useRouter} from "next/router";
import WidgetDesignerView from "@components/dashboards/designer/WidgetDesignerView";

/**
 * The widget designer opened on a draft, or on a published definition whose draft it opens.
 */
export default function WidgetDesignerPage() {
    const router = useRouter()
    if (!router.isReady) return null
    return <WidgetDesignerView id={router.query.id} dashboard={router.query.dashboard}/>
}
