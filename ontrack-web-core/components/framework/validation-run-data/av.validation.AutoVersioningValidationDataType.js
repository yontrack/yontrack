import {Space, Typography} from "antd";
import {FaArrowRight} from "react-icons/fa";
import {RunDataTitle, StatusPill} from "@components/framework/validation-run-data/RunDataParts";
import {RUN_DATA_CARD} from "@components/framework/validation-run-data/runDataModel";

/**
 * Whether a dependency is on its latest version, as the server decides it: both versions known
 * and equal.
 */
const isUpToDate = ({version, latestVersion}) => !!version && !!latestVersion && version === latestVersion

/** How long the check took: "1.2 s", "350 ms". */
const checkTime = (ms) => ms >= 1000 ? `${Math.round(ms / 100) / 10} s` : `${ms} ms`

/**
 * The version of a dependency, against its latest one (#2279).
 *
 * @param time How long the check took, in milliseconds
 * @param size `inline` (default) or `card`
 */
export default function AutoVersioningValidationDataType({project, version, latestVersion, path, time, size}) {
    const upToDate = isUpToDate({version, latestVersion})
    const pill = upToDate ?
        <StatusPill status="PASSED">Up to date</StatusPill> :
        <StatusPill status="FAILED">Behind</StatusPill>
    const versions =
        <Space size={6}>
            <Typography.Text code>{version || '?'}</Typography.Text>
            {
                !upToDate && <>
                    <FaArrowRight aria-label="latest" role="img"/>
                    <Typography.Text code>{latestVersion || '?'}</Typography.Text>
                </>
            }
        </Space>

    if (size !== RUN_DATA_CARD) {
        return (
            <Space size={6}>
                <Typography.Text strong>{project}</Typography.Text>
                {versions}
                {pill}
            </Space>
        )
    }

    return (
        <Space orientation="vertical" size={4} style={{width: '100%'}}>
            <RunDataTitle extra={pill}>Dependency version</RunDataTitle>
            <Typography.Text strong>{project}</Typography.Text>
            <Space size={6} wrap>
                <Typography.Text type="secondary" style={{fontSize: 12}}>uses</Typography.Text>
                <Typography.Text code>{version || '?'}</Typography.Text>
                {
                    !upToDate && <>
                        <FaArrowRight aria-hidden="true"/>
                        <Typography.Text type="secondary" style={{fontSize: 12}}>latest</Typography.Text>
                        <Typography.Text code>{latestVersion || '?'}</Typography.Text>
                    </>
                }
            </Space>
            <Typography.Text type="secondary" style={{fontSize: 12}}>
                {path && <Typography.Text type="secondary" code style={{fontSize: 12}}>{path}</Typography.Text>}
                {path && typeof time === 'number' && ' · '}
                {typeof time === 'number' && <span>checked in {checkTime(time)}</span>}
            </Typography.Text>
        </Space>
    )
}
