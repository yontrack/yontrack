import {Alert, Modal, Space, Tag, Typography} from "antd";
import Table from "@components/common/table/Table";
import {useRefresh} from "@components/common/RefreshUtils";
import {
    deleteWidgetDefinition,
    shareWidgetDefinition,
    useWidgetLibrary,
} from "@components/dashboards/library/WidgetLibraryService";
import {
    deleteConfirmationText,
    draftOrigin,
    libraryDrafts,
    publishedDefinitions,
} from "@components/dashboards/library/widgetLibraryModel";
import WidgetDefinitionActions from "@components/dashboards/library/WidgetDefinitionActions";
import ShareWidgetDefinitionConfirmation from "@components/dashboards/library/ShareWidgetDefinitionConfirmation";

const scopes = {
    PRIVATE: {text: "Private", title: "Seen by its owner only"},
    SHARED: {text: "Shared", color: "blue", title: "Seen by every user"},
}

const definitionName = (definition) =>
    definition.name || <Typography.Text type="secondary">No name</Typography.Text>

/**
 * The content of the widget library page: the published widget definitions the current user can
 * see, then their own drafts, each with the actions its `authorizations` give.
 */
export default function WidgetLibrary() {
    const [refreshState, refresh] = useRefresh()
    const {definitions, loading, error} = useWidgetLibrary({refreshState})
    // `Modal.useModal()` rather than the static `Modal.confirm`, which does not follow the theme
    const [modalApi, modalContextHolder] = Modal.useModal()

    const published = publishedDefinitions(definitions)
    const drafts = libraryDrafts(definitions)

    const onShare = (definition) => {
        modalApi.confirm({
            title: "Sharing a widget definition",
            content: <ShareWidgetDefinitionConfirmation definition={definition}/>,
            okText: "Share the widget definition",
            width: 520,
            onOk: async () => {
                const refusal = await shareWidgetDefinition(definition.id)
                if (refusal) {
                    modalApi.error({
                        title: "The widget definition was not shared",
                        content: refusal,
                    })
                } else {
                    refresh()
                }
            },
        })
    }

    const onDelete = (definition) => {
        const draft = definition.state === 'DRAFT'
        modalApi.confirm({
            title: draft ? "Deleting a draft" : "Deleting a widget definition",
            content: deleteConfirmationText(definition),
            okText: "Delete",
            okType: "danger",
            onOk: async () => {
                const refusal = await deleteWidgetDefinition(definition.id)
                if (refusal) {
                    // As the server words it: a definition in use says by how many dashboards
                    modalApi.error({
                        title: draft ? "The draft was not deleted" : "The widget definition was not deleted",
                        content: refusal,
                    })
                } else {
                    refresh()
                }
            },
        })
    }

    return (
        <Space orientation="vertical" size="large" style={{width: '100%'}}>
            {modalContextHolder}
            {
                error &&
                <Alert type="error" showIcon={true} title={error} data-testid="widget-library-error"/>
            }
            <section aria-labelledby="widget-library-definitions-title">
                <Typography.Title level={4} id="widget-library-definitions-title">
                    Widget definitions
                </Typography.Title>
                <Typography.Paragraph type="secondary">
                    The published widget definitions you can place on a dashboard: yours, and the ones
                    shared with every user.
                </Typography.Paragraph>
                <Table
                    data-testid="widget-library-definitions"
                    dataSource={published}
                    loading={loading}
                    rowKey="id"
                    pagination={false}
                    locale={{emptyText: "No widget definition yet."}}
                >
                    <Table.Column
                        key="name"
                        title="Name"
                        render={(_, definition) =>
                            <Space size={8}>
                                <Typography.Text strong={true}>{definitionName(definition)}</Typography.Text>
                                {
                                    definition.draft &&
                                    <Tag
                                        color="gold"
                                        title="You have a draft opened on this definition: see My drafts"
                                        data-testid={`widget-definition-draft-in-progress-${definition.id}`}
                                    >
                                        Draft in progress
                                    </Tag>
                                }
                            </Space>
                        }
                    />
                    <Table.Column
                        key="description"
                        title="Description"
                        dataIndex="description"
                    />
                    <Table.Column
                        key="scope"
                        title="Scope"
                        render={(_, definition) => {
                            const scope = scopes[definition.scope]
                            return scope
                                ? <Tag color={scope.color} title={scope.title}>{scope.text}</Tag>
                                : definition.scope
                        }}
                    />
                    <Table.Column
                        key="owner"
                        title="Owner"
                        render={(_, definition) =>
                            definition.owner
                                ? definition.owner.fullName
                                : <Typography.Text type="secondary" title="The account of the owner does not exist any longer">
                                    Unknown
                                </Typography.Text>
                        }
                    />
                    <Table.Column
                        key="actions"
                        title="Actions"
                        render={(_, definition) =>
                            <WidgetDefinitionActions
                                definition={definition}
                                onShare={onShare}
                                onDelete={onDelete}
                            />
                        }
                    />
                </Table>
            </section>
            <section aria-labelledby="widget-library-drafts-title">
                <Typography.Title level={4} id="widget-library-drafts-title">
                    My drafts
                </Typography.Title>
                <Typography.Paragraph type="secondary">
                    A draft is seen by you only, and is never placed on a dashboard. Publishing a draft
                    opened on a published definition replaces the content of that definition.
                </Typography.Paragraph>
                <Table
                    data-testid="widget-library-drafts"
                    dataSource={drafts}
                    loading={loading}
                    rowKey="id"
                    pagination={false}
                    locale={{emptyText: "You have no draft."}}
                >
                    <Table.Column
                        key="name"
                        title="Name"
                        render={(_, draft) =>
                            <Typography.Text strong={true}>{definitionName(draft)}</Typography.Text>
                        }
                    />
                    <Table.Column
                        key="description"
                        title="Description"
                        dataIndex="description"
                    />
                    <Table.Column
                        key="origin"
                        title="Draft of"
                        render={(_, draft) =>
                            <span data-testid={`widget-definition-draft-origin-${draft.id}`}>
                                {draftOrigin(draft.origin)}
                            </span>
                        }
                    />
                    <Table.Column
                        key="actions"
                        title="Actions"
                        render={(_, draft) =>
                            <WidgetDefinitionActions
                                definition={draft}
                                onShare={onShare}
                                onDelete={onDelete}
                            />
                        }
                    />
                </Table>
            </section>
        </Space>
    )
}
