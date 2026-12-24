"use client"

/**
 * One build, on a phone: the decision surface.
 *
 * Everything a person needs to answer "should I promote or deploy this build?"
 * and then act - what the build is, how far it has been promoted, where it is
 * deployed, whether it is green, and the two actions.
 *
 * **Validations are here on purpose**, even though validations are otherwise out
 * of scope for the mobile UI. Someone about to promote or deploy from a phone
 * needs to know whether the build passed; leaving it out would mean switching to
 * the desktop UI to check and switching back, which defeats the flow this whole
 * initiative exists to enable. They are a read-only list and nothing more - no
 * matrix, no filter, no drill-down into a run.
 *
 * The actions sit directly under the identity rather than at the foot of the
 * screen. The issue lists them last, but a validation list can be long, and a
 * user who already knows they want to promote should not have to scroll past
 * every stamp to reach the button.
 *
 * **A promotion carries the workflows it set off** (#1737), one nested line
 * each, tapping through to the run's own screen. A promotion with none - which
 * is most of them - renders nothing extra. See `MobilePromotionWorkflows`.
 *
 * **Agents show where a phone decides** (#2032): the header says whether the
 * build's commits were written with assistants (`AssistedBadge`), and each
 * promotion says when an agent promoted (`ActorBadge`). Nothing else on a phone
 * carries a badge - the mobile UI reads status, not administration - and the
 * promote sheet adds none: the person holding the phone is the one promoting.
 */

import {useState} from "react"
import {gql} from "graphql-request"
import Link from "next/link"
import {useRouter} from "next/navigation"
import {Typography} from "antd"
import {useQuery} from "@components/services/GraphQL"
import MobileScreen from "@components/mobile/layout/MobileScreen"
import MobileSectionList from "@components/mobile/layout/MobileSectionList"
import MobileAsyncContent from "@components/mobile/layout/MobileAsyncContent"
import {MobileEntityRow} from "@components/mobile/entities/MobileEntityList"
import MobileBuildActions from "@components/mobile/builds/MobileBuildActions"
import {deploymentName, useMobileBuildDeployments} from "@components/mobile/builds/useMobileDeployments"
import TimestampText from "@components/common/TimestampText"
import {PromotionLevelImage} from "@components/promotionLevels/PromotionLevelImage"
import ValidationChip from "@components/primitives/ValidationChip"
import {gqlValidationChipStamp} from "@components/primitives/ValidationChipFragments"
import {FaProjectDiagram, FaServer} from "react-icons/fa"
import SlotPipelineStatusLabel from "@components/extension/environments/SlotPipelineStatusLabel"
import {
    mobileBranchUri,
    mobileDeploymentUri,
    mobileProjectUri,
    mobileWorkflowInstanceUri,
} from "@components/mobile/mobileRoutes"
import DurationMs from "@components/common/DurationMs"
import WorkflowInstanceStatus from "@components/extension/workflows/WorkflowInstanceStatus"
import ActorBadge from "@components/common/actors/ActorBadge"
import {gqlSignatureActorFields} from "@components/common/actors/actors"
import AssistedBadge from "@components/extension/scm/assistants/AssistedBadge"
import {gqlAssistedChangeFields} from "@components/extension/scm/assistants/assistants"

/**
 * How many validation stamps the screen shows.
 *
 * The list is read, not paged: it is the evidence behind one decision. A build
 * with more stamps than this has a bigger problem than a phone screen - but the
 * screen must not silently show 50 of 80 and let a reader conclude the build is
 * green, so it says when there were more. The query returns every stamp of the
 * branch - `validations(size: 1)` limits the runs loaded per stamp to the one
 * shown, not the number of stamps (#2285) - and the screen slices the list.
 */
const VALIDATION_LIMIT = 50

/** The promotion medal, at a size that reads on a phone rather than as a dot. */
const MEDAL_SIZE = 20

/** The stamp icon on a validation chip. */
const CHIP_SIZE = 20

export default function MobileBuildScreen({id}) {

    /*
     * What a promotion made from this screen does to it.
     *
     * The screen refetches rather than patching its own copy of the promotions:
     * the run's id, its signature and its place among the level's last runs are
     * the server's answer, not something the phone can invent - and
     * `promotionRuns(lastPerLevel: true)` means a second promotion to a level
     * already shown *replaces* a row rather than adding one.
     *
     * A counter in the query's `deps`, as the favourite toggles use: the mobile
     * provider stack has no `EventsContextProvider`, and a phone shows one
     * screen at a time.
     */
    const [refresh, setRefresh] = useState(0)

    const router = useRouter()

    const query = useQuery(
        gql`
            query MobileBuild($id: Int!) {
                build(id: $id) {
                    id
                    name
                    # Already the release property when there is one, and the
                    # build's own name otherwise.
                    displayName
                    description
                    creation {
                        time
                        user
                    }
                    # Whether its commits were written with assistants (#2032)
                    ${gqlAssistedChangeFields}
                    branch {
                        id
                        name
                        displayName
                        project {
                            id
                            name
                        }
                    }
                    # What gates the two action entry points. Read exactly as the
                    # desktop UI reads it - see \`MobileBuildActions\`.
                    authorizations {
                        name
                        action
                        authorized
                    }
                    # The last run per level: a build promoted twice to the same
                    # level is still at that level once.
                    promotionRuns(lastPerLevel: true) {
                        id
                        creation {
                            time
                            user
                            # The agent which promoted, if any (#2032)
                            ${gqlSignatureActorFields}
                        }
                        promotionLevel {
                            id
                            name
                            image
                        }
                        # The workflows this promotion set off, if any - one
                        # nested line each, below the promotion's own row. Most
                        # promotions have none and render nothing extra.
                        #
                        # Resolved through a data loader (#1737), so asking for
                        # it on every row of the list costs a constant number of
                        # queries rather than five per row.
                        workflowInstances {
                            id
                            status
                            durationMs
                            workflow {
                                name
                            }
                        }
                    }
                    # One entry per stamp, with its latest run - which is what
                    # makes this a list rather than the desktop's matrix.
                    validations(size: 1) {
                        validationStamp {
                            ...ValidationChipStamp
                        }
                        validationRuns(count: 1) {
                            id
                            lastStatus {
                                creation {
                                    time
                                    user
                                }
                                statusID {
                                    id
                                    name
                                }
                            }
                        }
                    }
                }
            }
            ${gqlValidationChipStamp}
        `,
        {
            variables: {id: Number(id)},
            deps: [id, refresh],
        }
    )

    /*
     * No "no such build" state of its own: `build(id:)` is a non-null field, so
     * an id nobody can see comes back as a GraphQL error carrying the reason
     * rather than as a null. The error alert already says what happened.
     */
    /*
     * Deployments are a query of their own, and deliberately - see
     * `useMobileDeployments`. `currentDeployments` is absent from the schema on
     * an instance with no environments licence, which would fail the document
     * above and take the whole screen with it.
     */
    const {
        deployments,
        unsettled,
        failed,
        unavailable: deploymentsUnavailable,
    } = useMobileBuildDeployments(id, refresh)

    const build = query.data?.build
    const project = build?.branch?.project

    const promotions = build?.promotionRuns ?? []
    const foundValidations = build?.validations ?? []
    const validations = foundValidations.slice(0, VALIDATION_LIMIT)
    const moreValidations = foundValidations.length > VALIDATION_LIMIT

    return (
        <MobileScreen
            title={build ? (build.displayName || build.name) : "Build"}
            subtitle={
                // Both guarded: `Build.branch` is nullable in the schema, and a
                // subtitle is not worth crashing a screen over.
                build?.branch &&
                <>
                    {
                        project &&
                        <>
                            <Link href={mobileProjectUri(project.id)}>{project.name}</Link>
                            {' / '}
                        </>
                    }
                    <Link href={mobileBranchUri(build.branch.id)}>
                        {build.branch.displayName || build.branch.name}
                    </Link>
                </>
            }
        >
            <MobileAsyncContent
                state={query}
                errorMessage="Could not load the build."
                // A build always has an identity; the sections below say for
                // themselves when they are empty, and none of them being empty
                // is a state worth a screen-wide message.
                isEmpty={false}
                rows={8}
            >
                {
                    build &&
                    <div className="ot-mobile-stack">
                        <div className="ot-mobile-build-identity">
                            <Typography.Text type="secondary" data-testid="mobile-build-created">
                                <MobileSignature signature={build.creation}/>
                            </Typography.Text>
                            {/* Renders nothing for a build which is not assisted, or not computed */}
                            <AssistedBadge
                                assistedChange={build.assistedChange}
                                testId="mobile-build-assisted"
                            />
                        </div>
                        {
                            build.description &&
                            <Typography.Text data-testid="mobile-build-description">
                                {build.description}
                            </Typography.Text>
                        }

                        <MobileBuildActions
                            build={build}
                            onPromotion={() => setRefresh(count => count + 1)}
                            /*
                             * A deployment starts as a CANDIDATE: nothing has
                             * happened to the environment yet, and everything
                             * that still has to happen - the input a rule wants,
                             * an override, the run itself - is on the deployment
                             * screen. Taking the user straight there is the flow
                             * they asked for by tapping Deploy; landing them
                             * back on this screen with a new row to notice is
                             * not.
                             *
                             * A `push`, so the back gesture returns to the build
                             * rather than leaving the phone on a screen it has
                             * no way out of.
                             */
                            onDeployment={pipelineId => {
                                setRefresh(count => count + 1)
                                if (pipelineId) router.push(mobileDeploymentUri(pipelineId))
                            }}
                        />

                        <MobileSectionList
                            title="Promotions"
                            testId="mobile-build-promotions"
                            isEmpty={promotions.length === 0}
                            empty="This build has not been promoted."
                        >
                            {
                                promotions.map(run =>
                                    <MobileEntityRow
                                        key={run.id}
                                        testId={`mobile-build-promotion-${run.id}`}
                                        name={
                                            <span className="ot-mobile-inline">
                                                <PromotionLevelImage
                                                    promotionLevel={run.promotionLevel}
                                                    size={MEDAL_SIZE}
                                                />
                                                {run.promotionLevel?.name}
                                            </span>
                                        }
                                        context={
                                            <MobileSignature
                                                signature={run.creation}
                                                actorTestId={`mobile-build-promotion-actor-${run.id}`}
                                            />
                                        }
                                        /*
                                         * Decided here and not inside the
                                         * component: a component returning
                                         * `null` is still a truthy element, and
                                         * `MobileEntityRow` would then stack
                                         * every promotion row in the product
                                         * around an empty block.
                                         */
                                        details={
                                            run.workflowInstances?.length > 0 &&
                                            <MobilePromotionWorkflows run={run}/>
                                        }
                                    />
                                )
                            }
                        </MobileSectionList>

                        {
                            /*
                             * Deployments of this build which have not settled
                             * yet - one waiting on somebody, and one already on
                             * its way.
                             *
                             * Absent rather than empty, because unlike the three
                             * sections below it is not a facet of the build: a
                             * build with nothing pending has nothing to say
                             * here, and "no deployment is waiting" on every
                             * build screen would be a line nobody reads. It is
                             * also the only way into the deployment screen for a
                             * deployment somebody else started - CI usually -
                             * which is half of what #1725 is about, and the only
                             * way back into a RUNNING one at all, which is what
                             * makes completing or cancelling from a phone (#1736)
                             * more than "I started it here and have not navigated
                             * away".
                             *
                             * Rows stay links with no inline action. One action
                             * surface per deployment is what lets the deployment
                             * screen explain itself: a Complete button on a row
                             * has no room to say why it is off.
                             */
                            unsettled.length > 0 &&
                            <MobileSectionList
                                title="Deployments in progress"
                                testId="mobile-build-unsettled"
                                isEmpty={false}
                            >
                                {
                                    unsettled.map(pipeline =>
                                        <MobileEntityRow
                                            key={pipeline.id}
                                            testId={`mobile-build-unsettled-${pipeline.id}`}
                                            href={mobileDeploymentUri(pipeline.id)}
                                            name={
                                                <span className="ot-mobile-inline">
                                                    <FaServer aria-hidden="true"/>
                                                    {deploymentName(pipeline)}
                                                </span>
                                            }
                                            context={
                                                <span className="ot-mobile-inline">
                                                    {/*
                                                      Each row says which of the
                                                      two it is: "waiting" is
                                                      actively wrong for a running
                                                      deployment.
                                                    */}
                                                    <SlotPipelineStatusLabel status={pipeline.status}/>
                                                    <TimestampText
                                                        value={pipeline.start}
                                                        prefix="started"
                                                        relative
                                                    />
                                                </span>
                                            }
                                        />
                                    )
                                }
                            </MobileSectionList>
                        }

                        {
                            /*
                             * Deployments of this build which failed, and in a
                             * slot where it has not been deployed since.
                             * Absent rather than empty, like the section above,
                             * and display only (#1894): a failure is reported by
                             * the CI which ran the deployment, not decided on a
                             * phone. The row is still a way into the deployment
                             * screen, which says why it failed.
                             */
                            failed.length > 0 &&
                            <MobileSectionList
                                title="Failed deployments"
                                testId="mobile-build-failed"
                                isEmpty={false}
                            >
                                {
                                    failed.map(pipeline =>
                                        <MobileEntityRow
                                            key={pipeline.id}
                                            testId={`mobile-build-failed-${pipeline.id}`}
                                            href={mobileDeploymentUri(pipeline.id)}
                                            name={
                                                <span className="ot-mobile-inline">
                                                    <FaServer aria-hidden="true"/>
                                                    {deploymentName(pipeline)}
                                                </span>
                                            }
                                            context={
                                                <span className="ot-mobile-inline">
                                                    <SlotPipelineStatusLabel status={pipeline.status}/>
                                                    <TimestampText
                                                        value={pipeline.end ?? pipeline.start}
                                                        relative
                                                    />
                                                </span>
                                            }
                                        />
                                    )
                                }
                            </MobileSectionList>
                        }

                        <MobileSectionList
                            title="Deployments"
                            testId="mobile-build-deployments"
                            isEmpty={deployments.length === 0}
                            empty={
                                // Three states, not two. "Nowhere" is a fact
                                // about the build; "unavailable" is a fact about
                                // the instance, and saying the first for the
                                // second would be a lie.
                                deploymentsUnavailable
                                    ? "Deployments are not available on this instance."
                                    : "This build is not deployed anywhere."
                            }
                        >
                            {
                                deployments.map(pipeline =>
                                    <MobileEntityRow
                                        key={pipeline.id}
                                        testId={`mobile-build-deployment-${pipeline.id}`}
                                        name={
                                            <span className="ot-mobile-inline">
                                                <FaServer aria-hidden="true"/>
                                                {/*
                                                  Environment *and* qualifier: a
                                                  project can have two slots in
                                                  one environment and only the
                                                  qualifier tells them apart -
                                                  see `deploymentName`.
                                                */}
                                                {deploymentName(pipeline)}
                                            </span>
                                        }
                                        context={
                                            pipeline.end &&
                                            <TimestampText value={pipeline.end} prefix="deployed" relative/>
                                        }
                                    />
                                )
                            }
                        </MobileSectionList>

                        <MobileSectionList
                            title="Validations"
                            testId="mobile-build-validations"
                            isEmpty={validations.length === 0}
                            empty="This build has no validation."
                        >
                            {
                                validations.map(validation =>
                                    <li
                                        key={validation.validationStamp?.id}
                                        className="ot-mobile-row ot-mobile-row-chip"
                                    >
                                        {/*
                                          Not a `MobileEntityRow`: the chip is a
                                          bordered box that needs the row's whole
                                          width, rather than a name on one line
                                          with a context under it.

                                          It carries the stamp, the status in
                                          words and the status's own glyph, so
                                          the state survives greyscale. No href
                                          and no onClick: run detail is out of
                                          scope.
                                        */}
                                        <ValidationChip
                                            id={`mobile-build-validation-${validation.validationStamp?.id}`}
                                            validationStamp={validation.validationStamp}
                                            statusID={validation.validationRuns?.[0]?.lastStatus?.statusID}
                                            size={CHIP_SIZE}
                                        />
                                        <span className="ot-mobile-row-context">
                                            <TimestampText
                                                value={validation.validationRuns?.[0]?.lastStatus?.creation?.time}
                                                relative
                                            />
                                        </span>
                                    </li>
                                )
                            }
                        </MobileSectionList>
                        {
                            moreValidations &&
                            <Typography.Text type="secondary" data-testid="mobile-build-validations-truncated">
                                {`Only the first ${VALIDATION_LIMIT} validations are shown.`}
                            </Typography.Text>
                        }
                    </div>
                }
            </MobileAsyncContent>
        </MobileScreen>
    )
}

/**
 * The workflows a promotion set off, one line each, under its row.
 *
 * Not a trailing indicator on the row: `MobileEntityRow` allows exactly one
 * trailing action, so a *count* would need a disambiguation screen the moment a
 * promotion fires two workflows - and the desktop promotion run page already
 * answers this by rendering one card per instance rather than one aggregate. Not
 * a `/mobile/promotion-run/[id]` screen either: it would exist solely to hold a
 * list this screen can hold directly.
 *
 * `null` rather than an empty block for a promotion with no workflow, which is
 * most of them - `MobileEntityRow` then renders exactly the row it always did.
 */
function MobilePromotionWorkflows({run}) {
    const instances = run.workflowInstances ?? []
    if (instances.length === 0) return null
    return (
        <>
            {
                instances.map(instance =>
                    <Link
                        key={instance.id}
                        href={mobileWorkflowInstanceUri(instance.id)}
                        className="ot-mobile-row-detail"
                        data-testid={`mobile-build-promotion-workflow-${instance.id}`}
                    >
                        <span className="ot-mobile-inline">
                            <FaProjectDiagram aria-hidden="true"/>
                            {instance.workflow?.name}
                            <WorkflowInstanceStatus status={instance.status}/>
                            <DurationMs ms={instance.durationMs}/>
                        </span>
                    </Link>
                )
            }
        </>
    )
}

/**
 * "6 days ago by alice" - when something happened and who did it.
 *
 * Both halves of a `Signature`, and both optional: the user is dropped rather
 * than rendered as "by undefined" when the server did not record one.
 *
 * Who did it is an `ActorBadge`: a person is the bare name, as always, and an
 * agent is its badge - when the query selected the `actor`, which only the
 * promotions do.
 */
function MobileSignature({signature, actorTestId}) {
    return (
        <>
            <TimestampText value={signature?.time} relative/>
            {signature?.user ? ' ' : ''}
            <ActorBadge signature={signature} prefix="by" testId={actorTestId}/>
        </>
    )
}
