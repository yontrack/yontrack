import {useContext, useEffect, useRef, useState} from "react";
import {Alert, Badge, Button, Card, Col, Input, Modal, Row, Select, Space, Tabs, Typography} from "antd";
import {FaCheck} from "react-icons/fa";
import {publishDraft, saveDraft, validateContent} from "@components/dashboards/designer/WidgetDesignerService";
import {shareWidgetDefinition} from "@components/dashboards/library/WidgetLibraryService";
import {createDraftSaver} from "@components/dashboards/designer/draftSaver";
import {
    draftContent,
    parseViewText,
    problemsByArea,
    scopeChoice,
    viewText,
} from "@components/dashboards/designer/widgetDesignerModel";
import {UserContext} from "@components/providers/UserProvider";
import WidgetDesignerAssistant from "@components/dashboards/designer/assistant/WidgetDesignerAssistant";
import CodeEditor from "@components/dashboards/designer/CodeEditor";
import WidgetDesignerLayout from "@components/dashboards/designer/WidgetDesignerLayout";
import WidgetDesignerPreview from "@components/dashboards/designer/WidgetDesignerPreview";
import WidgetDesignerProblems from "@components/dashboards/designer/WidgetDesignerProblems";
import WidgetDesignerVariables from "@components/dashboards/designer/WidgetDesignerVariables";
import WidgetDesignerBlocks from "@components/dashboards/designer/blocks/WidgetDesignerBlocks";
import usePreviewRun from "@components/dashboards/designer/usePreviewRun";
import useWidgetViewSchema from "@components/dashboards/designer/useWidgetViewSchema";
import {viewCompletions, viewProblemLines} from "@components/dashboards/designer/viewTextAssist";

const SCOPES = [
    {value: "PRIVATE", label: "Private"},
    {value: "SHARED", label: "Shared"},
]

const SAVE_STATUS = {
    pending: "Changes not saved yet",
    saving: "Saving the draft…",
    saved: "Draft saved",
}

/**
 * The designer of a widget definition: the manual editor of a draft, with a live preview.
 *
 * - Every change is saved to the draft by itself, once the author stops typing (`draftSaver`):
 *   there is nothing to save by hand. The checks of a publication run on what was just saved, and
 *   their problems are shown against the area they belong to.
 * - The view is a text, which is not JSON at every keystroke: meanwhile the draft keeps the last
 *   view which was, and the text is a problem of its own.
 * - "Publish" is the only explicit action, and is refused while there are problems. The server
 *   checks again, and its refusal is shown.
 * - The scope is what the definition has once published: sharing is a step of its own on the
 *   server, done right after the publication when the author chose "Shared".
 * - The conversation with the assistant is there only when the user may use it (`assistant/use`:
 *   enabled, licensed and granted). Accepting a proposal is an edit like any other: it loads the
 *   proposal into the tabs, and saves the draft. Before each message, what waits is saved, so that
 *   the assistant reads the draft as it is on the screen.
 * - The view is edited in two tabs: *Blocks*, a form generated from the schema of the views, and
 *   *View*, its JSON, which is the source of truth - the form reads and rewrites it. The designer
 *   holds what the preview runs (`usePreviewRun`), so that the form shows what each binding
 *   resolves to in the same result.
 *
 * @param draft The draft: `DesignerDefinition` of `WidgetDesignerService`
 * @param published The published definition the draft was opened on, `null` for a new definition
 * @param canShare If the user can share a definition (`DashboardSharing`)
 * @param onPublished Called with the published definition `{id, name, scope, state}`
 * @param saveDelay How long the author must have stopped before a save, in milliseconds
 */
export default function WidgetDesigner({draft, published, canShare, onPublished, saveDelay = 600}) {

    const user = useContext(UserContext)
    const canUseAssistant = user?.authorizations?.assistant?.use === true

    const [content, setContent] = useState(() => draftContent(draft))
    const [problems, setProblems] = useState([])
    const [saveStatus, setSaveStatus] = useState({state: "saved"})
    const [publishing, setPublishing] = useState(false)
    const [refusal, setRefusal] = useState(null)
    // What the preview runs: the content as it was last saved, not as it is at each keystroke
    const [previewed, setPreviewed] = useState(() => ({
        name: draft.name,
        query: draft.query,
        variables: draft.variables ?? [],
        view: draft.view ?? null,
    }))

    // What the preview runs, held here for the Blocks tab
    const previewRun = usePreviewRun({query: previewed.query, variables: previewed.variables})
    const viewSchema = useWidgetViewSchema()

    const scopes = scopeChoice({published, canShare})
    const [scope, setScope] = useState(scopes.initial)

    // `Modal.useModal()` rather than the static `Modal`, which does not follow the theme
    const [modalApi, modalContextHolder] = Modal.useModal()

    // The last view which was JSON: what the draft keeps while the text is being written
    const lastView = useRef(draft.view ?? null)
    const validation = useRef(0)
    const saveFailed = useRef(false)

    const validate = async (toCheck) => {
        const mine = ++validation.current
        const result = await validateContent(toCheck)
        // The answer to an older content says nothing of the current one
        if (mine === validation.current && result.problems) {
            setProblems(result.problems)
        }
    }

    /**
     * What is sent to the server for a content: the view as an object.
     */
    const toSend = ({name, description, query, variables, viewText}) => {
        const parsed = parseViewText(viewText)
        if (parsed.ok) lastView.current = parsed.view
        return {name, description, query, variables, view: lastView.current}
    }

    // One saver for the life of the page; what it calls reads nothing but refs and its argument
    const [saver] = useState(() => createDraftSaver({
        delay: saveDelay,
        onStatus: (status) => {
            saveFailed.current = status.state === 'error'
            setSaveStatus(status)
        },
        save: async (toSave) => {
            const sent = toSend(toSave)
            setPreviewed({name: sent.name, query: sent.query, variables: sent.variables, view: sent.view})
            const saved = await saveDraft(draft.id, sent)
            if (saved.refusal) throw new Error(saved.refusal)
            await validate(sent)
        },
    }))

    // The problems of the draft as it was opened, and nothing left unsaved when leaving the page
    useEffect(() => {
        validate(toSend(draftContent(draft)))
        return () => {
            saver.flush()
        }
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [])

    const change = (changes) => {
        const changed = {...content, ...changes}
        setContent(changed)
        setRefusal(null)
        saver.schedule(changed)
    }

    // A proposal of the assistant replaces what it is about: the query, the variables and the view
    const acceptProposal = ({query, variables, view}) => {
        change({query, variables, viewText: viewText(view)})
    }

    const parsedView = parseViewText(content.viewText)
    const allProblems = parsedView.ok
        ? problems
        : [{location: "/view", code: "VIEW_NOT_JSON", message: parsedView.message}, ...problems]
    const areas = problemsByArea(allProblems)

    const publish = async () => {
        setPublishing(true)
        setRefusal(null)
        try {
            // The draft which is published is the one on the screen
            await saver.flush()
            if (saveFailed.current) return
            const result = await publishDraft(draft.id)
            if (result.refusal) {
                if (result.problems?.length > 0) {
                    validation.current++
                    setProblems(result.problems)
                } else {
                    setRefusal(result.refusal)
                }
                return
            }
            const definition = result.definition
            if (scope === 'SHARED' && definition.scope !== 'SHARED') {
                const shareRefusal = await shareWidgetDefinition(definition.id)
                if (shareRefusal) {
                    modalApi.warning({
                        title: "The widget definition was published, but it was not shared",
                        content: shareRefusal,
                        onOk: () => onPublished(definition),
                    })
                    return
                }
                onPublished({...definition, scope: 'SHARED'})
            } else {
                onPublished(definition)
            }
        } finally {
            setPublishing(false)
        }
    }

    const tab = (key, text) => (
        <span data-testid={`widget-designer-tab-${key}`}>
            {text}
            {
                areas[key].length > 0 &&
                <Badge
                    count={areas[key].length}
                    size="small"
                    style={{marginLeft: 8}}
                    title={areas[key].length === 1 ? "1 problem" : `${areas[key].length} problems`}
                />
            }
        </span>
    )

    const header = (
        <Card size="small">
            <Space orientation="vertical" style={{width: '100%'}}>
                <Row gutter={[12, 12]} align="bottom">
                    <Col flex="1 1 14em">
                        <Typography.Text type="secondary">
                            <label htmlFor="widget-designer-name">Name</label>
                        </Typography.Text>
                        <Input
                            id="widget-designer-name"
                            data-testid="widget-designer-name"
                            value={content.name}
                            status={areas.header.length > 0 ? "error" : undefined}
                            onChange={e => change({name: e.target.value})}
                        />
                    </Col>
                    <Col flex="2 1 20em">
                        <Typography.Text type="secondary">
                            <label htmlFor="widget-designer-description">Description</label>
                        </Typography.Text>
                        <Input
                            id="widget-designer-description"
                            data-testid="widget-designer-description"
                            value={content.description}
                            onChange={e => change({description: e.target.value})}
                        />
                    </Col>
                    <Col flex="0 0 10em">
                        <Typography.Text type="secondary">
                            <label htmlFor="widget-designer-scope">Scope</label>
                        </Typography.Text>
                        <div
                            data-testid="widget-designer-scope"
                            title={
                                scopes.editable
                                    ? "Shared: every user sees the definition once it is published. This cannot be undone."
                                    : scope === 'SHARED'
                                        ? "A shared widget definition cannot be made private again."
                                        : "You are not allowed to share this widget definition."
                            }
                        >
                            <Select
                                id="widget-designer-scope"
                                value={scope}
                                options={SCOPES}
                                disabled={!scopes.editable}
                                onChange={setScope}
                                style={{width: '100%'}}
                            />
                        </div>
                    </Col>
                    <Col flex="0 0 auto">
                        <Space>
                            <Typography.Text
                                type={saveStatus.state === 'error' ? "danger" : "secondary"}
                                data-testid="widget-designer-save-status"
                                role="status"
                            >
                                {
                                    saveStatus.state === 'error'
                                        ? `The draft was not saved: ${saveStatus.message}`
                                        : SAVE_STATUS[saveStatus.state]
                                }
                            </Typography.Text>
                            <Button
                                type="primary"
                                icon={<FaCheck aria-hidden={true}/>}
                                data-testid="widget-designer-publish"
                                disabled={allProblems.length > 0}
                                loading={publishing}
                                title={allProblems.length > 0 ? "A definition with problems cannot be published." : undefined}
                                onClick={publish}
                            >
                                Publish
                            </Button>
                        </Space>
                    </Col>
                </Row>
                <WidgetDesignerProblems area="header" problems={areas.header}/>
                {
                    refusal &&
                    <Alert
                        type="error"
                        showIcon={true}
                        title="The widget definition was not published"
                        description={refusal}
                        data-testid="widget-designer-publication-refused"
                    />
                }
                {
                    published &&
                    <Typography.Text type="secondary" data-testid="widget-designer-draft-of">
                        This is a draft of the &quot;{published.name}&quot; widget definition: the dashboards keep
                        displaying the published one until this draft is published in its place.
                    </Typography.Text>
                }
            </Space>
        </Card>
    )

    const editor = (
        <Card size="small">
            <Tabs
                items={[
                    {
                        key: "query",
                        label: tab("query", "Query"),
                        children: <Space orientation="vertical" style={{width: '100%'}}>
                            <WidgetDesignerProblems area="query" problems={areas.query}/>
                            <CodeEditor
                                name="query"
                                mode="graphqlschema"
                                label="GraphQL query"
                                value={content.query}
                                problems={areas.query}
                                onChange={query => change({query})}
                            />
                        </Space>,
                    },
                    {
                        key: "variables",
                        label: tab("variables", "Variables"),
                        children: <Space orientation="vertical" style={{width: '100%'}}>
                            <WidgetDesignerProblems area="variables" problems={areas.variables}/>
                            <WidgetDesignerVariables
                                variables={content.variables}
                                onChange={variables => change({variables})}
                            />
                        </Space>,
                    },
                    {
                        key: "blocks",
                        label: <span data-testid="widget-designer-tab-blocks">Blocks</span>,
                        children: <WidgetDesignerBlocks
                            viewText={content.viewText}
                            onChange={viewText => change({viewText})}
                            schema={viewSchema}
                            data={previewRun.result.data}
                            variables={previewRun.values}
                            variableNames={(content.variables ?? []).map(it => it.name).filter(it => !!it)}
                        />,
                    },
                    {
                        key: "view",
                        label: tab("view", "View"),
                        // Always mounted, so that Ace's undo takes back a change made in the Blocks tab
                        forceRender: true,
                        children: <Space orientation="vertical" style={{width: '100%'}}>
                            <WidgetDesignerProblems area="view" problems={areas.view}/>
                            <CodeEditor
                                name="view"
                                mode="json"
                                label="View, as JSON"
                                value={content.viewText}
                                problems={viewProblemLines(areas.view, content.viewText)}
                                completions={viewSchema ? viewCompletions(viewSchema) : []}
                                onChange={viewText => change({viewText})}
                            />
                        </Space>,
                    },
                ]}
            />
        </Card>
    )

    return (
        <>
            {modalContextHolder}
            <WidgetDesignerLayout
                header={header}
                conversation={
                    canUseAssistant &&
                    <WidgetDesignerAssistant
                        draftId={draft.id}
                        onAccept={acceptProposal}
                        beforeSend={() => saver.flush()}
                    />
                }
                editor={editor}
                preview={
                    <WidgetDesignerPreview
                        name={previewed.name}
                        query={previewed.query}
                        variables={previewed.variables}
                        view={previewed.view}
                        run={previewRun}
                    />
                }
            />
        </>
    )
}
