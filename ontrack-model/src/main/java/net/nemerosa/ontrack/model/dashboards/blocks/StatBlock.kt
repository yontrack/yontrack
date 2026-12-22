package net.nemerosa.ontrack.model.dashboards.blocks

import org.springframework.stereotype.Component

/**
 * One value, with a title, a unit and a link.
 */
@Component
class StatBlock : AbstractBlock(
    key = "Stat",
    name = "Stat",
    description = "One value shown large - a count, a sum, a name, a date - with an optional title above it, " +
            "an optional unit after it and an optional link.",
    options = blockOptions {
        text("title", "Title above the value")
        value("value", "Value to show. Its format is the one of its binding.", required = true)
        text("unit", "Unit shown after the value, as in builds or %")
        tone("tone", "Tone of the value - success, warning, error, info or neutral - shown by its colour and an icon")
        text(
            "link",
            "Where the value leads when clicked: a page of Yontrack, as in /project/12, or an http(s) address. " +
                    "Anything else is not a link."
        )
    },
)
