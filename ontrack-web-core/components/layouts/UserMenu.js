import {Drawer, Menu, Typography} from "antd";
import {useContext, useEffect, useState} from "react";
import {UserContext} from "@components/providers/UserProvider";
import {
    FaAdjust,
    FaBars,
    FaBitbucket,
    FaCertificate,
    FaCode,
    FaCog,
    FaCogs,
    FaExpandArrowsAlt,
    FaFileDownload,
    FaGithub,
    FaGitlab,
    FaGlobe,
    FaHeartbeat,
    FaHistory,
    FaInfo,
    FaJenkins,
    FaJira,
    FaLayerGroup,
    FaList,
    FaMagic,
    FaMailBulk,
    FaMedal,
    FaMobileAlt,
    FaPaperPlane,
    FaProjectDiagram,
    FaPuzzlePiece,
    FaReceipt,
    FaRobot,
    FaServer,
    FaShieldAlt,
    FaSignOutAlt,
    FaStamp,
    FaTable,
    FaTag,
    FaTags,
    FaUser,
    FaUserCog,
    FaUsers,
    FaWrench
} from "react-icons/fa";
import {MainLayoutContext} from "@components/layouts/MainLayout";
import UserMenuItemLink from "@components/layouts/UserMenuItemLink";
import {useRefData} from "@components/providers/RefDataProvider";
import SonarqubeIcon from "@components/extension/sonarqube/SonarqubeIcon";
import {federatedSignOut} from "@components/security/federatedSignOut";
import {DESKTOP_HOME} from "@components/mobile/mobileRoutes";
import Link from "next/link";
import TFCIcon from "@components/extension/tfc/TFCIcon";
import ThemeSwitch from "@components/layouts/ThemeSwitch";
import {switchToMobileUI} from "@components/mobile/desktopPreference";

export function useUserMenu() {
    const [open, setOpen] = useState(false);

    return {
        open,
        setOpen,
    }
}


export const groupIcons = {
    configurations: <FaList/>,
    system: <FaCog/>,
    user: <FaUser/>,
    information: <FaInfo/>,
}

export default function UserMenu({userMenu}) {

    // The desktop home, not the current page: the next person on a shared device must not land
    // where this one left off. And the identity provider's session ends too (#1734).
    const logout = () => federatedSignOut({returnTo: DESKTOP_HOME})

    const {toggleExpansion} = useContext(MainLayoutContext)
    const {version} = useRefData()

    const user = useContext(UserContext)
    const [items, setItems] = useState([])

    const expandFullView = () => {
        toggleExpansion()
    }

    const itemIcons = {
        'core/config/labels': <FaTags/>,
        'core/config/predefined-promotion-levels': <FaMedal/>,
        'core/config/predefined-validation-stamps': <FaStamp/>,
        'core/admin/account-management': <FaUsers/>,
        'core/admin/agents': <FaRobot/>,
        'core/admin/my-agents': <FaRobot/>,
        'core/admin/events': <FaHistory/>,
        'core/admin/health': <FaHeartbeat/>,
        'core/admin/jobs': <FaCogs/>,
        'core/admin/settings': <FaWrench/>,
        'core/admin/userProfile': <FaUserCog/>,
        'core/dashboards/widget-library': <FaPuzzlePiece/>,
        'core/ref/resources': <FaFileDownload/>,
        'extension/jenkins/configurations': <FaJenkins/>,
        'extension/github/configurations': <FaGithub/>,
        'extension/jira/configurations': <FaJira/>,
        'extension/auto-versioning/audit/global': <FaMagic/>,
        'extension/notifications/subscriptions/global': <FaPaperPlane/>,
        'extension/notifications/recordings': <FaMailBulk/>,
        'extension/workflows/audit': <FaProjectDiagram/>,
        'extension/environments/environments': <FaServer/>,
        'extension/findings/fan-out': <FaShieldAlt/>,
        'extension/license/info': <FaCertificate/>,
        'extension/audit-trail/status': <FaShieldAlt/>,
        'extension/casc/casc': <FaCode/>,
        'extension/queue/records': <FaBars/>,
        'extension/sonarqube/configurations': <SonarqubeIcon/>,
        'extension/stash/configurations': <FaBitbucket/>,
        'extension/bitbucket-cloud/configurations': <FaBitbucket/>,
        'extension/gitlab/configurations': <FaGitlab/>,
        'extension/notifications/webhooks': <FaPaperPlane/>,
        'extension/notifications/http/configurations': <FaGlobe/>,
        'extension/hook/hook-records': <FaReceipt/>,
        'extension/tfc/configurations': <TFCIcon/>,
        'extension/github/ingestion/hook-payloads': <FaGithub/>,
        'extension/scorecard/estates': <FaLayerGroup/>,
        'extension/scorecard/scorecards': <FaTable/>,
        'extension/agents/actions': <FaRobot/>,
        'extension/ai/agent-actions': <FaRobot/>,
        'extension/ai/agent-actions-audit': <FaRobot/>,
    }

    useEffect(() => {
        const menu = []
        // All groups
        user?.userMenuGroups?.forEach(group => {
            menu.push({
                key: group.id,
                label: group.name,
                icon: groupIcons[group.id],
                children: group.items.map(item => ({
                    key: `${item.extension}-${item.id}`,
                    icon: itemIcons[`${item.extension}/${item.id}`],
                    label: <UserMenuItemLink item={item}/>,
                }))
            })
            menu.push({
                type: 'divider',
            })
        })
        // GraphiQL
        menu.push({
            key: 'graphiql',
            label: <Link href="/graphiql">GraphiQL</Link>,
            title: "GraphQL IDE",
            icon: <FaCode/>,
        })
        // Separator
        menu.push({
            type: 'divider',
        })
        // Full view toggle
        menu.push({
            key: 'expand',
            label: "Full view",
            icon: <FaExpandArrowsAlt/>,
            onClick: expandFullView,
        })
        // Mobile version. Shown to everyone, not only to phones: the desktop
        // UI is also where someone lands after choosing it on a phone, and that
        // choice is remembered per device rather than per user agent.
        //
        // The switch to the desktop UI is one-way navigationally - every link on
        // every desktop page stays on it - so this entry is the only thing
        // standing between a phone user who once tapped "open the desktop
        // version" and being stranded on it for good.
        menu.push({
            key: 'mobile',
            label: "Mobile version",
            title: "Switch this device to the mobile version of Yontrack",
            icon: <FaMobileAlt/>,
            onClick: switchToMobileUI,
        })
        // Theme switch. Not selectable and not closing the drawer, so the user
        // can compare the themes without reopening the menu each time.
        menu.push({
            key: 'theme',
            label: <ThemeSwitch/>,
            icon: <FaAdjust/>,
        })
        // Separator
        menu.push({
            type: 'divider',
        })
        // Adding predefined "Sign out"
        // Not working in local development mode
        menu.push({
            key: 'logout',
            label: "Sign out",
            icon: <FaSignOutAlt/>,
            onClick: logout,
        })
        // Version
        menu.push({
            type: 'divider',
        })
        menu.push({
            key: 'version',
            label: <Typography.Text type="secondary">Version: {version}</Typography.Text>,
            icon: <FaTag/>,
            disabled: true,
        })
        // Registers the menu
        setItems(menu)
    }, [user])

    const onClose = () => {
        userMenu.setOpen(false)
    }

    const onClick = () => {
        onClose()
    };

    return (
        <>
            <Drawer placement="right"
                    open={userMenu.open}
                    closable={false}
                    onClose={onClose}
            >
                <Menu mode="inline"
                      selectable={false}
                      items={items}
                      onClick={onClick}
                >
                </Menu>
            </Drawer>
        </>
    )
}
