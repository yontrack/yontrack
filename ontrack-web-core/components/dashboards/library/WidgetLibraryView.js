import {useContext} from "react";
import {Alert} from "antd";
import {FaPlus} from "react-icons/fa";
import StandardPage from "@components/layouts/StandardPage";
import {CloseToHomeCommand, Command} from "@components/common/Commands";
import {widgetDesignerUri} from "@components/common/Links";
import {UserContext} from "@components/providers/UserProvider";
import WidgetLibrary from "@components/dashboards/library/WidgetLibrary";

/**
 * The widget library page: the widget definitions of the current user and the shared ones.
 *
 * It is for who edits dashboards (`DashboardEdition`): the "Widget library" entry of the user menu
 * is absent for anybody else, and so are the content of the page and its "New widget definition"
 * command - which opens the designer page on nothing - when it is reached by its address.
 */
export default function WidgetLibraryView() {
    const user = useContext(UserContext)
    const canEdit = user.authorizations?.dashboard?.edit === true
    return (
        <StandardPage
            pageTitle="Widget library"
            commands={[
                canEdit &&
                <Command
                    key="new"
                    icon={<FaPlus/>}
                    href={widgetDesignerUri()}
                    text="New widget definition"
                    testId="widget-library-new"
                />,
                <CloseToHomeCommand key="home"/>,
            ].filter(Boolean)}
        >
            {
                canEdit
                    ? <WidgetLibrary/>
                    : <Alert
                        type="warning"
                        showIcon={true}
                        title="The widget library is for the users who can edit dashboards."
                        data-testid="widget-library-not-allowed"
                    />
            }
        </StandardPage>
    )
}
