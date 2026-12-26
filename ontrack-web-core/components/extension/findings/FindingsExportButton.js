import {Button, Dropdown, Tooltip} from "antd";
import {FaDownload, FaExclamationTriangle} from "react-icons/fa";
import {gql} from "graphql-request";
import {useQuery} from "@components/services/GraphQL";

/**
 * The formats of an export of findings, in the order of the menu.
 */
export const FINDINGS_EXPORT_FORMATS = [
    {format: 'sarif', label: 'SARIF', description: 'SARIF 2.1.0, for code scanning tools'},
    {format: 'html', label: 'HTML report', description: 'A report to read or to print as a PDF'},
    {format: 'csv', label: 'CSV', description: 'One row per finding, for a spreadsheet'},
]

/** Text of the export button, for a number of findings. */
export const findingsExportText = (count) =>
    count === 1 ? 'Export 1 finding' : `Export ${count} findings`

/**
 * Export of the findings a findings page lists, all of them and not only its page, as SARIF, HTML
 * or CSV (#2300), warning when there are more of them than an export holds.
 *
 * @param count Number of findings matching the filter of the page — 0 while the page is loading,
 * so that the button never offers the export of a filter with the count of the previous one
 * @param uriOf Download URI of the export for a format
 */
export default function FindingsExportButton({count, uriOf}) {
    const {data: maxRows} = useQuery(
        gql`
            query FindingsExportMaxRows {
                findingsExportMaxRows
            }
        `,
        {
            dataFn: data => data.findingsExportMaxRows,
        }
    )
    return <FindingsExportMenu count={count} maxRows={maxRows} uriOf={uriOf}/>
}

/**
 * The menu of the export of findings, see `FindingsExportButton`.
 *
 * Each entry of the menu is a plain link, so that the browser streams the file to the disk.
 *
 * @param count Number of findings matching the filter of the page
 * @param maxRows Maximum number of findings of an export, if known
 * @param uriOf Download URI of the export for a format
 */
export function FindingsExportMenu({count, maxRows, uriOf}) {
    const truncated = maxRows !== undefined && maxRows !== null && count > maxRows
    const button = (
        <Button
            icon={truncated ? <FaExclamationTriangle aria-hidden="true"/> : <FaDownload aria-hidden="true"/>}
            disabled={!count}
            data-testid="findings-export"
        >
            {findingsExportText(count ?? 0)}
        </Button>
    )
    return (
        <Dropdown
            trigger={['click']}
            disabled={!count}
            menu={{
                items: FINDINGS_EXPORT_FORMATS.map(({format, label, description}) => ({
                    key: format,
                    label: (
                        <a
                            href={uriOf(format)}
                            download
                            title={description}
                            data-testid={`findings-export-${format}`}
                        >
                            {label}
                        </a>
                    ),
                })),
            }}
        >
            {
                truncated ?
                    <Tooltip
                        title={`Only the first ${maxRows} of these ${count} findings will be exported: narrow the filter to get them all.`}
                    >
                        <span data-testid="findings-export-truncated">{button}</span>
                    </Tooltip> :
                    button
            }
        </Dropdown>
    )
}
