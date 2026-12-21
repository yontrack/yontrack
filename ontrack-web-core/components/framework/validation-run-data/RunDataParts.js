import {Space, Tag, theme, Tooltip, Typography} from "antd";
import FindingSeverityCountTag from "@components/extension/findings/FindingSeverityCountTag";
import {findingSeverityColor, severityName} from "@components/extension/findings/findingsModel";
import {
    CHML_SEVERITIES,
    STATUS_COLORS,
    chmlStatus,
    chmlThresholdTexts,
    formatCount,
    RUN_DATA_CARD,
    thresholdTexts,
    thresholdZones,
} from "@components/framework/validation-run-data/runDataModel";

/**
 * The building blocks of the run data displays (#2279), shared by the types: the colour only ever
 * doubles a text, never replaces it (WCAG 1.4.1).
 */

export {STATUS_COLORS}

/** Title of a card section: its name on the left, an optional detail on the right. */
export function RunDataTitle({children, extra}) {
    return (
        <div style={{display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8}}>
            <Typography.Text type="secondary" strong style={{fontSize: 11, textTransform: 'uppercase', letterSpacing: '.06em'}}>
                {children}
            </Typography.Text>
            {extra}
        </div>
    )
}

/** A large figure, with a smaller text after it. */
export function BigFigure({value, suffix, testId = 'run-data-big'}) {
    return (
        <div style={{display: 'flex', alignItems: 'baseline', gap: 8}} data-testid={testId}>
            <span style={{fontSize: 24, fontWeight: 700, lineHeight: 1.1, fontVariantNumeric: 'tabular-nums'}}>
                {value}
            </span>
            {suffix && <Typography.Text type="secondary">{suffix}</Typography.Text>}
        </div>
    )
}

/**
 * A bar split in proportional segments, drawn as an image whose label spells out the segments.
 *
 * @param segments `{value, color}` per segment; empty ones are left out
 * @param label Text of the bar for a screen reader
 * @param width Width of the bar, all the width available by default
 * @param height Height of the bar
 */
export function ProportionBar({segments, label, width = '100%', height = 8, testId}) {
    const {token} = theme.useToken()
    const total = segments.reduce((sum, it) => sum + it.value, 0)
    return (
        <div
            role="img"
            aria-label={label}
            data-testid={testId}
            style={{
                display: 'flex',
                width,
                height,
                borderRadius: height,
                overflow: 'hidden',
                backgroundColor: token.colorFillSecondary,
                flex: width === '100%' ? undefined : 'none',
            }}
        >
            {
                total > 0 && segments.filter(it => it.value > 0).map((it, index) =>
                    <span
                        key={index}
                        style={{
                            width: `${it.value * 100 / total}%`,
                            backgroundColor: it.color,
                            borderLeft: index > 0 ? `2px solid ${token.colorBgElevated}` : undefined,
                        }}
                    />
                )
            }
        </div>
    )
}

/**
 * The thresholds of a config in words, each one after a square of the colour of its status;
 * nothing when there are none.
 */
export function ThresholdLine({warning, failure, extra, testId = 'run-data-thresholds'}) {
    if (!warning && !failure && !extra) return null
    const square = (color) => <Swatch color={color}/>
    return (
        <Space size={[12, 0]} wrap data-testid={testId} style={{fontSize: 12}}>
            {warning && <Typography.Text type="secondary">{square(STATUS_COLORS.WARNING)}{warning}</Typography.Text>}
            {failure && <Typography.Text type="secondary">{square(STATUS_COLORS.FAILED)}{failure}</Typography.Text>}
            {extra && <Typography.Text type="secondary">{extra}</Typography.Text>}
        </Space>
    )
}

/** A small square of colour, before the text it stands for. */
export function Swatch({color}) {
    return <span aria-hidden="true" style={{display: 'inline-block', width: 8, height: 8, borderRadius: 2, backgroundColor: color, marginRight: 5}}/>
}

/** The thresholds in words, as a tooltip text: "Warns below 70% · Fails below 50%". */
export const thresholdsTooltip = ({warning, failure}) =>
    [warning, failure].filter(Boolean).join(' · ') || undefined

/** Wraps an inline display in a tooltip when there is a text for it. */
export function WithTooltip({title, children}) {
    return title ? <Tooltip title={title}><span>{children}</span></Tooltip> : children
}

/**
 * A value drawn against its thresholds: the zones of the statuses, a tick per threshold and a
 * mark at the value.
 *
 * @param config Threshold config
 * @param value Value to draw
 * @param scale Upper end of the scale, 100 for a percentage
 * @param unit Unit of the value and of the thresholds
 */
export function ThresholdGauge({config, value, scale, unit = ''}) {
    const {token} = theme.useToken()
    const gauge = thresholdZones(config, value, scale)
    if (!gauge) return null
    const {max, zones, ticks} = gauge
    const ratio = (v) => Math.min(100, Math.max(0, v * 100 / max))
    const position = (v) => `${ratio(v)}%`
    // The label of the value stays inside the gauge, whatever the value
    const labelPosition = `${Math.min(94, Math.max(6, ratio(value)))}%`
    // The colours of the statuses, lightened: the zones are a backdrop to the mark of the value
    const zoneColor = (status) => `${STATUS_COLORS[status]}59`
    const texts = thresholdTexts(config, unit)
    return (
        <div
            role="img"
            aria-label={`${value}${unit} — ${thresholdsTooltip(texts)}`}
            data-testid="run-data-gauge"
            style={{position: 'relative', height: 34, margin: '4px 0'}}
        >
            <div style={{position: 'absolute', top: 4, left: 0, right: 0, height: 8, borderRadius: 8, overflow: 'hidden', display: 'flex'}}>
                {zones.map((zone, index) =>
                    <span key={index} style={{width: `${(zone.to - zone.from) * 100 / max}%`, backgroundColor: zoneColor(zone.status)}}/>
                )}
            </div>
            {ticks.map(tick =>
                <span
                    key={tick}
                    aria-hidden="true"
                    style={{position: 'absolute', top: 2, left: position(tick), width: 1, height: 12, backgroundColor: token.colorTextSecondary}}
                />
            )}
            <span
                aria-hidden="true"
                style={{position: 'absolute', top: 0, left: position(value), width: 2, height: 16, marginLeft: -1, backgroundColor: token.colorText, borderRadius: 1}}
            />
            <span
                aria-hidden="true"
                style={{position: 'absolute', top: 17, left: labelPosition, transform: 'translateX(-50%)', fontSize: 11, fontWeight: 700}}
            >
                {value}{unit}
            </span>
        </div>
    )
}

/** Short text of a status, for a pill. */
export function StatusPill({status, children}) {
    const color = STATUS_COLORS[status]
    return (
        <Tag
            variant="solid"
            style={color ? {backgroundColor: color, borderColor: color, color: '#ffffff'} : undefined}
        >
            {children}
        </Tag>
    )
}


/**
 * Counts per severity, shared by the CHML and findings run data.
 *
 * Inline: a count tag per severity, a zero one muted, plus the unknown and accepted counts when
 * there are some. Card: a tile per severity, the one which crossed a threshold of the config
 * outlined with that threshold, a proportional bar and the thresholds in words.
 *
 * @param levels Counts per severity: `CRITICAL`, `HIGH`, `MEDIUM`, `LOW`
 * @param unknown Count of the unknown severity, findings only
 * @param accepted Count of the accepted findings, findings only
 * @param size `inline` or `card`
 * @param config CHML config of the stamp, if any
 * @param title Title of the card
 */
export function SeverityCounts({levels, unknown = 0, accepted = 0, size, config, title}) {
    const {token} = theme.useToken()
    const count = (severity) => levels?.[severity] ?? 0
    const texts = chmlThresholdTexts(config)

    if (size !== RUN_DATA_CARD) {
        return (
            <WithTooltip title={thresholdsTooltip(texts)}>
                <Space size={0} wrap>
                    {CHML_SEVERITIES.map(severity =>
                        <FindingSeverityCountTag key={severity} severity={severity} count={count(severity)} short={true}/>
                    )}
                    {unknown > 0 && <FindingSeverityCountTag severity="UNKNOWN" count={unknown} short={true}/>}
                    {accepted > 0 && <Typography.Text type="secondary" style={{fontSize: 12}}>· {formatCount(accepted)} accepted</Typography.Text>}
                </Space>
            </WithTooltip>
        )
    }

    // The level whose threshold gave the status, if any
    const crossed = chmlStatus(config, levels)
    const trippedLevel = crossed?.level
    const trippedValue = crossed?.status === 'FAILED' ? config.failedLevel.value : config?.warningLevel?.value
    const extras = [
        accepted > 0 ? `${formatCount(accepted)} accepted` : null,
        unknown > 0 ? `${formatCount(unknown)} unknown` : null,
    ].filter(Boolean).join(' · ')

    return (
        <Space orientation="vertical" size={8} style={{width: '100%'}}>
            <RunDataTitle>{title}</RunDataTitle>
            <div style={{display: 'grid', gridTemplateColumns: 'repeat(4, 1fr)', gap: 6}}>
                {CHML_SEVERITIES.map(severity => {
                    const n = count(severity)
                    const {background, text} = findingSeverityColor(severity)
                    const isTripped = severity === trippedLevel
                    return (
                        <div
                            key={severity}
                            data-testid={`run-data-severity-${severity}`}
                            data-tripped={isTripped ? 'true' : undefined}
                            style={{
                                position: 'relative',
                                borderRadius: 6,
                                padding: '4px 8px',
                                backgroundColor: n > 0 ? background : 'transparent',
                                color: n > 0 ? text : token.colorTextSecondary,
                                border: n > 0 ? `1px solid ${background}` : `1px dashed ${token.colorBorder}`,
                                outline: isTripped ? `2px solid ${token.colorText}` : undefined,
                                outlineOffset: 1,
                            }}
                        >
                            <div style={{fontSize: 11, fontWeight: 600}}>{severityName(severity)}</div>
                            <div style={{fontSize: 18, fontWeight: 700, lineHeight: 1.2, fontVariantNumeric: 'tabular-nums'}}>
                                {formatCount(n)}
                            </div>
                            {
                                isTripped &&
                                <span style={{position: 'absolute', top: 3, right: 6, fontSize: 10, fontWeight: 700}}>
                                    ≥ {trippedValue}
                                </span>
                            }
                        </div>
                    )
                })}
            </div>
            <ProportionBar
                label={CHML_SEVERITIES.map(severity => `${count(severity)} ${severity.toLowerCase()}`).join(', ')}
                segments={CHML_SEVERITIES.map(severity => ({
                    value: count(severity),
                    color: findingSeverityColor(severity).background,
                }))}
            />
            <ThresholdLine warning={texts.warning} failure={texts.failure} extra={extras || null}/>
        </Space>
    )
}
