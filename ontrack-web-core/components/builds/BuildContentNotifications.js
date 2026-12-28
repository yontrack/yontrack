import NotificationRecordingsTable from "@components/extension/notifications/NotificationRecordingsTable";

/**
 * The *Notifications* block of the *Activity* section of the build page (#2307): the notifications
 * sent for this build.
 */
export default function BuildContentNotifications({build}) {
    return (
        <div id="notifications" data-testid="notifications" className="ot-build-subblock">
            <h3 className="ot-build-subblock-title">Notifications</h3>
            <div className="ot-build-subblock-table">
                <NotificationRecordingsTable
                    entity={{
                        type: 'BUILD',
                        id: build.id,
                    }}
                    sourceId="entity-subscription"
                />
            </div>
        </div>
    )
}
