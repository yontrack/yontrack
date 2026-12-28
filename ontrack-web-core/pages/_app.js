import 'antd/dist/reset.css'
import '@/styles/globals.css'
import '@/styles/build-page.css'
import '@/styles/build-page-promotions.css'
import '@/styles/build-page-validations.css'
import '@/styles/build-page-side.css'
import '@/styles/build-page-sections.css'
import 'react-grid-layout/css/styles.css'
import 'react-resizable/css/styles.css'
import 'reactflow/dist/style.css'
import UserContextProvider from "@components/providers/UserProvider";
import EventsContextProvider from "@components/common/EventsContext";
import PreferencesContextProvider from "@components/providers/PreferencesProvider";
import RefDataContextProvider from "@components/providers/RefDataProvider";
import Head from "next/head";
import {useRouter} from "next/router";
import {SessionProvider} from "next-auth/react"
// Ace editors modes & themes
import 'ace-builds/src-noconflict/ace';
import 'ace-builds/src-noconflict/mode-yaml';
import 'ace-builds/src-noconflict/mode-json';
import 'ace-builds/src-noconflict/mode-graphqlschema';
import 'ace-builds/src-noconflict/theme-github';
import 'ace-builds/src-noconflict/theme-github_dark';
import 'ace-builds/src-noconflict/ext-searchbox';
import MessageContextProvider from "@components/providers/MessageProvider";
import AuthProvider from "@components/providers/AuthProvider";
import LoadingAggregator from "@components/providers/LoadingAggregator";
import ThemeProvider from "@components/providers/ThemeProvider";
import ThemePreferenceSync from "@components/theme/ThemePreferenceSync";
import NextApp from "next/app";
import {AIChatProvider} from "@components/extension/ai/chat/AIChatProvider";

export default function App({Component, pageProps}) {

    const router = useRouter()

    return (
        <>
            <Head>
                <link rel="shortcut icon" href={`${router.basePath}/favicon.ico`}/>
            </Head>
            <SessionProvider>
                {/*
                  Outermost, above the message provider, so antd's portalled
                  surfaces - messages, modals, drawers - are themed too.
                */}
                <ThemeProvider>
                    <MessageContextProvider>
                        <AuthProvider>
                            <UserContextProvider>
                                <PreferencesContextProvider>
                                    <RefDataContextProvider>
                                        <EventsContextProvider>
                                            <LoadingAggregator>
                                                <ThemePreferenceSync/>
                                                {/*
                                                  The AI chat (#2309) above the pages, so that the
                                                  conversation of its drawer carries across them.
                                                  The mobile UI is not under `pages/`.
                                                */}
                                                <AIChatProvider>
                                                    <Component {...pageProps} />
                                                </AIChatProvider>
                                            </LoadingAggregator>
                                        </EventsContextProvider>
                                    </RefDataContextProvider>
                                </PreferencesContextProvider>
                            </UserContextProvider>
                        </AuthProvider>
                    </MessageContextProvider>
                </ThemeProvider>
            </SessionProvider>
        </>
    )
}

/**
 * Renders every page per request rather than prerendering it (#2297), so that the scripts Next
 * writes into a page carry the nonce of the Content-Security-Policy - see
 * `Document.getInitialProps` in `_document.js`. A custom `getInitialProps` here is what turns
 * Next's automatic static optimization off; it adds nothing to the page's props.
 */
App.getInitialProps = async (appContext) => NextApp.getInitialProps(appContext)
