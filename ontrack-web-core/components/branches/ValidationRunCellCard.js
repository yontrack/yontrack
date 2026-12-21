import {useEffect, useState} from "react";
import {Popover, Space, theme, Typography} from "antd";
import Link from "next/link";
import {FaArrowRight} from "react-icons/fa";
import ValidationStampImage from "@components/validationStamps/ValidationStampImage";
import ValidationRunStatus from "@components/validationRuns/ValidationRunStatus";
import AnnotatedDescription from "@components/common/AnnotatedDescription";
import TimestampText from "@components/common/TimestampText";
import Duration from "@components/common/Duration";
import ActorBadge from "@components/common/actors/ActorBadge";
import {buildKnownName} from "@components/common/Titles";
import {validationRunUri} from "@components/common/Links";
import {useLoadedPopover} from "@components/common/useLoadedPopover";

/**
 * Header: the stamp and its description, the status of the latest run, the build and the time of
 * that status.
 */
function HeaderSection({build, validationStamp, run}) {
    return (
        <Space orientation="vertical" size={4} style={{width: '100%'}} data-testid="validation-run-cell-card-header">
            <Space size={8}>
                <ValidationStampImage validationStamp={validationStamp} size={24}/>
                <Typography.Text strong>{validationStamp.name}</Typography.Text>
            </Space>
            {
                (validationStamp.description || validationStamp.annotatedDescription) &&
                <Typography.Text type="secondary">
                    <AnnotatedDescription entity={validationStamp} disabled={false}/>
                </Typography.Text>
            }
            <Space size={8} wrap>
                <ValidationRunStatus status={run.lastStatus} tooltip={false}/>
                <Typography.Text type="secondary">
                    {buildKnownName(build)}
                    {' · '}
                    <TimestampText value={run.lastStatus.creation.time} relative={true}/>
                </Typography.Text>
            </Space>
        </Space>
    )
}

/**
 * Run: the description of the latest status, who set it and when, and the run time.
 */
function RunSection({run}) {
    return (
        <Space orientation="vertical" size={0} style={{width: '100%'}} data-testid="validation-run-cell-card-run">
            {
                (run.lastStatus.description || run.lastStatus.annotatedDescription) &&
                <AnnotatedDescription entity={run.lastStatus} disabled={false}/>
            }
            <Typography.Text type="secondary" italic style={{fontSize: '75%'}}>
                <TimestampText prefix="Created on" value={run.lastStatus.creation.time}/>
                {' '}
                <ActorBadge signature={run.lastStatus.creation} prefix="by"/>
            </Typography.Text>
            {
                Boolean(run.runInfo?.runTime) &&
                <Typography.Text>
                    Ran in <Duration
                    seconds={run.runInfo.runTime}
                    displaySeconds={true}
                    displaySecondsInTooltip={false}
                />
                </Typography.Text>
            }
        </Space>
    )
}

/**
 * Footer: the hint that a click on the cell changes the status, and the links.
 */
function FooterSection({run}) {
    const {token} = theme.useToken()
    return (
        <div
            data-testid="validation-run-cell-card-footer"
            style={{
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
                gap: 8,
                borderTop: `1px solid ${token.colorBorderSecondary}`,
                paddingTop: 8,
            }}
        >
            <Typography.Text type="secondary" style={{fontSize: '85%'}}>Click to change the status</Typography.Text>
            <Link href={validationRunUri(run)} style={{display: 'inline-flex', alignItems: 'center', gap: 4}}>
                Run details <FaArrowRight aria-hidden="true" focusable="false"/>
            </Link>
        </div>
    )
}

/**
 * The sections of the card, in their order of display. Each one returns `null` when it has
 * nothing to show, and is then not drawn. The State (#2283, #2284), Run data (#2279) and
 * History (#2278) sections come with their own issues, at their place in this list:
 * Header, State, Run, Run data, History, Footer.
 */
const SECTIONS = [
    HeaderSection,
    RunSection,
    FooterSection,
]

/**
 * The hover card of a validation cell in the branch builds view (#2277): one card for every cell,
 * one fixed width whatever the stamp, built from sections.
 *
 * It opens on the hover and on the focus of `children`, and steps aside while `hidden` - while
 * the quick transition opened by a click on the cell is open. It stays open when the pointer
 * moves into it, so that its links can be clicked. Escape dismisses it. Its links are for the pointer:
 * from the keyboard, the quick transition opened by Enter offers the same navigation ("Open run").
 *
 * A section which needs more data than the branch page loads runs its own query, conditioned on
 * `popover.requested`, and the card is shown once all of them have finished (#2190). None does yet.
 *
 * @param build Build of the cell
 * @param validationStamp Validation stamp of the cell
 * @param run Latest run of the stamp for the build
 * @param hidden Whether the card must stay closed
 * @param children Trigger of the card
 */
export default function ValidationRunCellCard({build, validationStamp, run, hidden, children}) {
    const popover = useLoadedPopover()
    const loaded = true
    const popoverProps = popover.props(loaded)

    const [open, setOpen] = useState(false)

    // The card closes when the quick transition opens, and stays closed after it: until the
    // trigger is hovered or focused again. Adjusted during the render, not in an effect.
    const [wasHidden, setWasHidden] = useState(hidden)
    if (hidden !== wasHidden) {
        setWasHidden(hidden)
        if (hidden) setOpen(false)
    }

    // Escape dismisses the card wherever the focus is: a card opened by the pointer too (WCAG 1.4.13)
    const shown = open && !hidden
    useEffect(() => {
        if (!shown) return undefined
        const onKeyDown = (e) => {
            if (e.key === 'Escape') setOpen(false)
        }
        document.addEventListener('keydown', onKeyDown)
        return () => document.removeEventListener('keydown', onKeyDown)
    }, [shown])

    const onOpenChange = (value) => {
        popoverProps.onOpenChange(value)
        // While hidden, antd still reports the pointer entering - but not it leaving, the card
        // being closed for it: ignoring both
        if (!hidden) setOpen(value)
    }

    return (
        <Popover
            styles={popoverProps.styles}
            trigger={['hover', 'focus']}
            placement="bottom"
            open={shown}
            onOpenChange={onOpenChange}
            content={
                <div
                    data-testid={`validation-run-cell-card-${run.id}`}
                    style={{width: 360, maxHeight: '60vh', overflowY: 'auto'}}
                >
                    <Space orientation="vertical" size={12} style={{width: '100%'}}>
                        {SECTIONS.map((Section, index) =>
                            <Section
                                key={index}
                                build={build}
                                validationStamp={validationStamp}
                                run={run}
                            />
                        )}
                    </Space>
                </div>
            }
        >
            <span style={{display: 'inline-block'}}>
                {children}
            </span>
        </Popover>
    )
}
