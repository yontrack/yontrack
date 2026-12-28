import {Popover, Space, Typography} from "antd";
import ValidationChip from "@components/primitives/ValidationChip";
import {validationStampUri} from "@components/common/Links";
import AnnotatedDescription from "@components/common/AnnotatedDescription";
import ValidationRunLink from "@components/validationRuns/ValidationRunLink";
import ValidationRunQuickTransition from "@components/validationRuns/ValidationRunQuickTransition";
import ValidationRunStatus from "@components/validationRuns/ValidationRunStatus";
import ValidationRunData from "@components/framework/validation-run-data/ValidationRunData";
import Timestamp from "@components/common/Timestamp";
import RunInfo from "@components/common/RunInfo";
import ActorBadge from "@components/common/actors/ActorBadge";

/**
 * One run in a status group of the Validations section (#2307), with the same pieces as a row of
 * `ValidationRunTable`, laid out compactly: the stamp, the run, the status with its quick-transition
 * popover (#1940), the data, the time and the actor.
 *
 * The status keeps the test ID of the table (`validation-run-table-status-<id>`), so that a test
 * finds it the same way in both views.
 *
 * @param run Run, as loaded by the `ValidationRunTableContent` fragment
 * @param onStatusChanged Called once the status of the run has changed
 */
export default function ValidationRunRow({run, onStatusChanged}) {
    const status = run.lastStatus
    return (
        <div className="ot-build-vrow" role="listitem" data-testid={`build-validation-run-${run.id}`}>
            <span className="ot-build-vrow-stamp">
                <Popover
                    title={run.validationStamp?.name}
                    content={<AnnotatedDescription entity={run.validationStamp}/>}
                    placement="rightBottom"
                >
                    <span>
                        <ValidationChip
                            id={`validation-chip-${run.id}`}
                            validationStamp={run.validationStamp}
                            statusID={status?.statusID}
                            displayStatus={false}
                            href={run.validationStamp ? validationStampUri(run.validationStamp) : undefined}
                        />
                    </span>
                </Popover>
                <ValidationRunLink run={run}/>
            </span>
            <span className="ot-build-vrow-status">
                {
                    onStatusChanged ?
                        <ValidationRunQuickTransition
                            run={run}
                            label={`${run.validationStamp?.name} — ${status.statusID.name}`}
                            onChange={onStatusChanged}
                        >
                            {({open}) => <ValidationRunStatus
                                id={`validation-run-table-status-${run.id}`}
                                status={status}
                                tooltip={!open}
                            />}
                        </ValidationRunQuickTransition> :
                        <ValidationRunStatus id={`validation-run-table-status-${run.id}`} status={status}/>
                }
                {run.data && <span className="ot-build-vrow-data"><ValidationRunData data={run.data}/></span>}
            </span>
            <span className="ot-build-vrow-time">
                <Space size={4} wrap>
                    <Timestamp value={status.creation.time} fontSize="100%" italic={false}/>
                    {run.runInfo && <RunInfo info={run.runInfo} mode="minimal"/>}
                </Space>
            </span>
            <span className="ot-build-vrow-actor">
                <Typography.Text type="secondary">
                    <ActorBadge signature={status.creation}/>
                </Typography.Text>
            </span>
            {
                status.description &&
                <span className="ot-build-vrow-desc">
                    <AnnotatedDescription entity={status}/>
                </span>
            }
        </div>
    )
}
