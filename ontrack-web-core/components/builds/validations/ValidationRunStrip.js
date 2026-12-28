import {getValidationRunStatusConfig} from "@components/validationRuns/ValidationRunStatusConfig";
import {useTheme} from "@components/providers/ThemeProvider";
import {runCount, stripRuns, stripSummary} from "@components/builds/validations/validationStampRows";

/**
 * The strip of the last runs of a stamp on a build, in the *By stamp* view of the Validations
 * section (#2312): one bar per run, oldest on the left, in the colour of its status mark, then the
 * total number of runs of the stamp.
 *
 * Colour is never alone (WCAG 1.4.1): each bar has its title, and the strip a summary of its
 * statuses as accessible name, its bars being hidden from assistive technologies.
 *
 * @param validation Item of `Build.validations`, with at least one run
 * @param testId Test ID of the strip
 */
export default function ValidationRunStrip({validation, testId}) {

    const {resolvedTheme} = useTheme()
    const runs = stripRuns(validation)
    const total = runCount(validation)

    const colour = (statusID) => {
        const config = getValidationRunStatusConfig(statusID?.id)
        return config.tier === 'root' ? config.fill : config.color?.[resolvedTheme]
    }

    return (
        <span
            className="ot-build-vstrip"
            role="img"
            aria-label={stripSummary(validation.validationStamp.name, runs)}
            data-testid={testId}
        >
            <span className="ot-build-vstrip-bars" aria-hidden="true">
                {
                    runs.map(run => (
                        <span
                            key={run.id}
                            className="ot-build-vstrip-bar"
                            title={`#${run.runOrder} ${run.lastStatus?.statusID?.name ?? ''}`}
                            style={{backgroundColor: colour(run.lastStatus?.statusID)}}
                        />
                    ))
                }
            </span>
            {
                total > 1 &&
                <span className="ot-build-vstrip-count" aria-hidden="true">{total} runs</span>
            }
        </span>
    )
}
