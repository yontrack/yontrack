import Head from "next/head";
import {title} from "@components/common/Titles";
import MainPage from "@components/layouts/MainPage";
import {homeBreadcrumbs} from "@components/common/Breadcrumbs";
import UserProfileTokens from "@components/core/admin/userProfile/UserProfileTokens";
import {homeUri} from "@components/common/Links";
import {CloseCommand} from "@components/common/Commands";
import PageSection from "@components/common/PageSection";
import UserAccountCommand from "@components/core/admin/userProfile/UserAccountCommand";
import UserProfileGroups from "@components/core/admin/userProfile/UserProfileGroups";
import UserProfileTitle from "@components/core/admin/userProfile/UserProfileTitle";
import AgentWriteModes from "@components/extension/ai/AgentWriteModes";
import MCPOAuthGrants from "@components/extension/mcp/oauth/MCPOAuthGrants";
import {useMCPOAuthAvailable} from "@components/extension/mcp/oauth/useMCPOAuthAvailable";

export default function UserProfileView() {
    const mcpAvailable = useMCPOAuthAvailable()
    return (
        <>
            <Head>
                {title("User profile")}
            </Head>
            <MainPage
                title={<UserProfileTitle/>}
                breadcrumbs={homeBreadcrumbs()}
                commands={[
                    <UserAccountCommand key="account"/>,
                    <CloseCommand key="close" href={homeUri()}/>,
                ]}
            >
                <PageSection title="API tokens" padding={true}>
                    <UserProfileTokens/>
                </PageSection>
                {
                    mcpAvailable &&
                    <PageSection id="mcp-oauth-grants-section" title="Authorized clients" padding={true}>
                        <MCPOAuthGrants/>
                    </PageSection>
                }
                <PageSection title="Groups" padding={true}>
                    <UserProfileGroups/>
                </PageSection>
                <PageSection title="Agent write mode" padding={true}>
                    <AgentWriteModes/>
                </PageSection>
            </MainPage>
        </>
    )
}