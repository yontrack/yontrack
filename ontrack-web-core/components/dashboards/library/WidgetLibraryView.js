import {useContext} from "react";
import {Alert} from "antd";
import StandardPage from "@components/layouts/StandardPage";
import {CloseToHomeCommand} from "@components/common/Commands";
import {UserContext} from "@components/providers/UserProvider";
import WidgetLibrary from "@components/dashboards/library/WidgetLibrary";

/**
 * The widget library page: the widget definitions of the current user and the shared ones.
 *
 * It is for who edits dashboards (`DashboardEdition`): the "Widget library" entry of the user menu
 * is absent for anybody else, and so is the content of the page when it is reached by its address.
 *
 * "New" is not here yet: it opens the designer page (#2238) and goes into `commands`, before
 * the close command.
 */
export default function WidgetLibraryView() {
    const user = useContext(UserContext)
    const canEdit = user.authorizations?.dashboard?.edit === true
    return (
        <StandardPage
            pageTitle="Widget library"
            commands={[
                <CloseToHomeCommand key="home"/>,
            ]}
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
