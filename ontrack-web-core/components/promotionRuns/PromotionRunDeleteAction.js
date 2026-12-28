import {Button, message, Popconfirm, Popover, Spin, Tooltip} from "antd";
import {FaTrashAlt} from "react-icons/fa";
import {usePromotionRunDeletion} from "@components/promotionRuns/usePromotionRunDeletion";

/**
 * Deletes a promotion run, behind a confirmation.
 *
 * The mutation itself lives in `usePromotionRunDeletion` so that a host which wants the capability
 * without this arrangement can take it - see ADR 0003.
 *
 * `presentation`: `'icon'` (default) a bare trash icon; `'compact'` a focusable 22px icon-only button
 * with a tooltip and an `aria-label` - the promotion rows of the build page (#2307). `className`
 * styles the compact button.
 */
export default function PromotionRunDeleteAction({promotionRun, onDeletion, presentation = 'icon', className}) {

    const [messageApi, contextHolder] = message.useMessage()

    const {deletePromotionRun, deleting} = usePromotionRunDeletion({
        onDeletion,
        // Without this a refused deletion is completely silent: the confirmation closes, the spinner
        // stops and the row simply stays, which reads as the click having missed.
        onError: (error) => messageApi.error(error ?? "Could not delete the promotion."),
    })

    const label = promotionRun.promotionLevel?.name ?
        `Delete this promotion to ${promotionRun.promotionLevel.name}` :
        "Delete this promotion"

    return (
        <>
            {contextHolder}
            {
                presentation === 'compact' ?
                    <Popconfirm
                        title="Deleting a promotion"
                        description="Are you sure to delete this promotion? This cannot be undone."
                        okText="Confirm deletion"
                        okType="danger"
                        onConfirm={() => deletePromotionRun(promotionRun)}
                    >
                        {/* The tooltip inside the confirmation, which needs a child taking a ref */}
                        <span style={{display: 'inline-flex'}}>
                            <Tooltip title={label}>
                                <Button
                                    type="text"
                                    size="small"
                                    className={className}
                                    icon={<FaTrashAlt aria-hidden="true"/>}
                                    aria-label={label}
                                    loading={deleting}
                                    data-testid={`build-promotion-delete-${promotionRun.id}`}
                                />
                            </Tooltip>
                        </span>
                    </Popconfirm> :
                    <Popover content="Deletes this promotion.">
                        <Popconfirm
                            title="Deleting a promotion"
                            description="Are you sure to delete this promotion? This cannot be undone."
                            okText="Confirm deletion"
                            okType="danger"
                            onConfirm={() => deletePromotionRun(promotionRun)}
                        >
                            {
                                deleting ?
                                    <Spin size="small"/> :
                                    <FaTrashAlt data-testid={`build-promotion-delete-${promotionRun.id}`} className="ot-command"/>
                            }

                        </Popconfirm>
                    </Popover>
            }
        </>
    )
}
