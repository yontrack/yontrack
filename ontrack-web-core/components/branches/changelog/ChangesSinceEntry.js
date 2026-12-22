import {Space, Spin, Typography} from "antd";
import {FaChevronLeft, FaFilter} from "react-icons/fa";
import {PromotionLevelImage} from "@components/promotionLevels/PromotionLevelImage";
import TimestampText from "@components/common/TimestampText";
import {distanceText} from "@components/branches/changelog/changesSinceModel";

/** Width of the icon slot every entry of the menu starts with, so that all labels line up. */
const ICON_SLOT_WIDTH = 24

/** Size of a promotion badge in the menu. */
const BADGE_SIZE = 20

const entryIcon = (entry) => {
    switch (entry.group) {
        case 'promotion':
            return <PromotionLevelImage promotionLevel={entry.promotionLevel} size={BADGE_SIZE}
                                       disabled={!!entry.disabledReason}/>
        case 'filter':
            return <FaFilter/>
        default:
            return <FaChevronLeft/>
    }
}

/**
 * A row of the "Changes since" menu: its icon in a fixed-width slot, then its content, so that the
 * labels of all the rows line up.
 *
 * The icon is rendered here rather than through the `icon` of the antd menu item: antd spaces an
 * item icon by cloning a class onto it, which `PromotionLevelImage` does not forward, and the badge
 * then touched its label (#2295).
 *
 * @param testId Test ID of the row
 * @param iconTestId Test ID of the icon slot
 * @param icon Icon of the row
 * @param children Content of the row, after the icon
 */
export const ChangesSinceRow = ({testId, iconTestId, icon, children}) =>
    <Space size={10} align="center" data-testid={testId}>
        <span
            data-testid={iconTestId}
            style={{
                display: 'inline-flex',
                justifyContent: 'center',
                alignItems: 'center',
                flex: 'none',
                width: `${ICON_SLOT_WIDTH}px`,
            }}
        >
            {icon}
        </span>
        {children}
    </Space>

/**
 * An entry of the "Changes since" menu: its icon, its label, the build it resolves to and how far
 * back it is - or why it has none.
 *
 * @param entry Entry of the menu, from `resolvedEntries`
 * @param loading Whether the entries are still being resolved
 */
export default function ChangesSinceEntry({entry, loading = false}) {
    return (
        <ChangesSinceRow
            testId={`changes-since-${entry.key}`}
            iconTestId={`changes-since-icon-${entry.key}`}
            icon={entryIcon(entry)}
        >
            <Space orientation="vertical" size={0}>
                <Typography.Text disabled={!!entry.disabledReason}>{entry.label}</Typography.Text>
                <Typography.Text type="secondary" style={{fontSize: 12}}>
                    {
                        entry.build ?
                            <>
                                {entry.build.displayName ?? entry.build.name}
                                {' · '}
                                <TimestampText value={entry.build.creation?.time} format="D MMM HH:mm"/>
                            </> :
                            (entry.disabledReason ?? (loading ? <Spin size="small"/> : ''))
                    }
                </Typography.Text>
            </Space>
            {
                entry.build &&
                <Typography.Text type="secondary" style={{fontSize: 12}}>{distanceText(entry.distance)}</Typography.Text>
            }
        </ChangesSinceRow>
    )
}
