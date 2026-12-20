import {useContext, useEffect, useRef, useState} from "react";
import {useRouter} from "next/router";
import Link from "next/link";
import {Alert} from "antd";
import StandardPage from "@components/layouts/StandardPage";
import LoadingContainer from "@components/common/LoadingContainer";
import HomeLink from "@components/common/HomeLink";
import {CloseCommand} from "@components/common/Commands";
import {
    dashboardWithNewWidgetDefinitionUri,
    widgetDesignerUri,
    widgetLibraryUri,
} from "@components/common/Links";
import {UserContext} from "@components/providers/UserProvider";
import WidgetDesigner from "@components/dashboards/designer/WidgetDesigner";
import {openDesignerDraft} from "@components/dashboards/designer/WidgetDesignerService";

/**
 * The widget designer page: where a widget definition is created and edited.
 *
 * - Opened on nothing, it creates a draft; opened on a published definition, it opens its draft,
 *   or the one the user already has on it. Either way the page then takes the address of the
 *   draft: coming back to it comes back to the same draft.
 * - It is reached from the widget library, and from "Add a widget" on a dashboard in edition -
 *   `dashboard` is then the dashboard to go back to once the definition is published.
 *
 * @param id ID of a draft or of a published definition, nothing for a new definition
 * @param dashboard UUID of the dashboard the designer was opened from, if any
 */
export default function WidgetDesignerView({id, dashboard}) {
    return (
        <StandardPage
            pageTitle="Widget designer"
            breadcrumbs={[
                <HomeLink key="home"/>,
                <Link key="library" href={widgetLibraryUri()}>Widget library</Link>,
            ]}
            commands={[
                <CloseCommand
                    key="close"
                    href={dashboard ? `/?dashboard=${encodeURIComponent(dashboard)}` : widgetLibraryUri()}
                />,
            ]}
        >
            <WidgetDesignerContent id={id} dashboard={dashboard}/>
        </StandardPage>
    )
}

/**
 * The content of the designer page: the draft to work on, then the designer itself.
 *
 * It is for who edits dashboards (`DashboardEdition`): for anybody else nothing is created, and
 * the server would refuse it anyway.
 */
export function WidgetDesignerContent({id, dashboard}) {

    const router = useRouter()
    const user = useContext(UserContext)
    const canEdit = user.authorizations?.dashboard?.edit === true
    const canShare = user.authorizations?.dashboard?.share === true

    // `{draft, published}`, `{refusal}` or `{notFound}` - nothing while the draft is being opened
    const [opened, setOpened] = useState(null)
    // What was asked for and the draft it gave are the same thing to open: taking the address of
    // the draft which was just created must not create another one
    const asked = useRef([])

    useEffect(() => {
        const key = id ?? ''
        if (canEdit && !asked.current.includes(key)) {
            asked.current = [key]
            setOpened(null)
            openDesignerDraft(id).then(result => {
                // Another definition was asked for meanwhile
                if (asked.current[0] !== key) return
                setOpened(result)
                if (result.draft && result.draft.id !== id) {
                    asked.current = [key, result.draft.id]
                    router.replace(widgetDesignerUri({id: result.draft.id, dashboard}))
                }
            })
        }
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [canEdit, id])

    const onPublished = (definition) => {
        router.push(
            dashboard
                ? dashboardWithNewWidgetDefinitionUri(dashboard, definition.id)
                : widgetLibraryUri()
        )
    }

    if (!canEdit) {
        return (
            <Alert
                type="warning"
                showIcon={true}
                title="The widget designer is for the users who can edit dashboards."
                data-testid="widget-designer-not-allowed"
            />
        )
    }
    if (!opened) {
        return <LoadingContainer loading={true}/>
    }
    if (opened.notFound) {
        return (
            <Alert
                type="warning"
                showIcon={true}
                title="This widget definition no longer exists, or you cannot see it."
                description={<Link href={widgetLibraryUri()}>Back to the widget library</Link>}
                data-testid="widget-designer-not-found"
            />
        )
    }
    if (opened.refusal) {
        return (
            <Alert
                type="error"
                showIcon={true}
                title="The widget definition cannot be edited"
                description={opened.refusal}
                data-testid="widget-designer-refused"
            />
        )
    }
    return (
        <WidgetDesigner
            // A draft is the state of the designer: another draft is another designer
            key={opened.draft.id}
            draft={opened.draft}
            published={opened.published}
            canShare={canShare}
            onPublished={onPublished}
            resumed={opened.resumed === true}
        />
    )
}
