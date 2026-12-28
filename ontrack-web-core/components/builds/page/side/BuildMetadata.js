import {Alert} from "antd";
import {Dynamic} from "@components/common/Dynamic";
import PropertyComponent from "@components/framework/properties/PropertyComponent";
import ActorBadge from "@components/common/actors/ActorBadge";
import TimestampText from "@components/common/TimestampText";
import {messageAlertType, sortBuildMetadata} from "@components/builds/page/side/buildMetadataModel";

function Property({build, property}) {
    return <PropertyComponent property={property} entityType="BUILD" entityId={build.id}/>
}

function Information({build, info}) {
    return <Dynamic path={`framework/information/${info.shortName}/Display`} props={{info, entity: build}}/>
}

/**
 * Metadata of a build, in the side panel of the build page (#2307): the read-only display of what
 * the *Details* drawer shows - its properties and its information - through their own `Display`
 * components. The drawer stays where they are edited.
 *
 * @param build Build with its `creation`, `properties` and `information`
 */
export default function BuildMetadata({build}) {
    const {message, rows, runInfo, metaInfo, otherProperties, otherInformation} = sortBuildMetadata(build)
    const hasBuildBlock = rows.length > 0 || !!runInfo
    const moreCount = otherProperties.length + otherInformation.length

    return (
        <section className="ot-build-panel ot-build-side-metadata" aria-label="Build details" data-testid="build-metadata">
            {
                message &&
                // A note, not an alert: it is part of the page, and is not announced as it loads
                <Alert
                    className="ot-build-side-message"
                    role="note"
                    type={messageAlertType(message.value.type)}
                    title={<Property build={build} property={message}/>}
                    data-testid="build-metadata-message"
                />
            }

            <h4 className="ot-build-side-heading">Created</h4>
            <div className="ot-build-side-created" data-testid="build-metadata-creation">
                <ActorBadge signature={build.creation}/>
                {
                    build.creation?.time &&
                    <span className="ot-build-side-muted"><TimestampText value={build.creation.time}/></span>
                }
            </div>

            {
                hasBuildBlock && <>
                    <h4 className="ot-build-side-heading">Build</h4>
                    <dl className="ot-build-side-kv">
                        {
                            rows.map(row =>
                                <div key={row.id} className="ot-build-side-kv-row" data-testid={`build-metadata-${row.id}`}>
                                    <dt>{row.label}</dt>
                                    <dd className={row.mono ? "ot-build-mono" : undefined}>
                                        {
                                            row.properties.map(property =>
                                                <div key={property.shortName}>
                                                    <Property build={build} property={property}/>
                                                </div>
                                            )
                                        }
                                    </dd>
                                </div>
                            )
                        }
                        {
                            runInfo &&
                            <div className="ot-build-side-kv-row" data-testid="build-metadata-run-info">
                                <dt>Run</dt>
                                <dd><Information build={build} info={runInfo}/></dd>
                            </div>
                        }
                    </dl>
                </>
            }

            {
                metaInfo && <>
                    <h4 className="ot-build-side-heading">Meta-info</h4>
                    <div data-testid="build-metadata-meta-info">
                        <Property build={build} property={metaInfo}/>
                    </div>
                </>
            }

            {
                moreCount > 0 &&
                <details className="ot-build-side-more" data-testid="build-metadata-more">
                    <summary>More ({moreCount})</summary>
                    <dl className="ot-build-side-list">
                        {
                            otherProperties.map(property =>
                                <div key={property.shortName} data-testid={`build-metadata-property-${property.shortName}`}>
                                    <dt>{property.type.name}</dt>
                                    <dd><Property build={build} property={property}/></dd>
                                </div>
                            )
                        }
                        {
                            otherInformation.map(info =>
                                <div key={info.shortName} data-testid={`build-metadata-information-${info.shortName}`}>
                                    <dt>{info.title}</dt>
                                    <dd><Information build={build} info={info}/></dd>
                                </div>
                            )
                        }
                    </dl>
                </details>
            }
        </section>
    )
}
