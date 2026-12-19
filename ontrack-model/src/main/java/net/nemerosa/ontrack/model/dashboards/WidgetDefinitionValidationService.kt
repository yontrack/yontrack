package net.nemerosa.ontrack.model.dashboards

/**
 * The checks which make the content of a [widget definition][WidgetDefinition] publishable.
 *
 * Publishing runs them and refuses a definition with problems; they can also be run on their own,
 * on a content which is neither saved nor published. Both give the same verdict.
 */
interface WidgetDefinitionValidationService {

    /**
     * Checks a content, never stopping at the first problem.
     *
     * @return The problems of the content, none when it can be published
     */
    fun validate(content: WidgetDefinitionContent): List<WidgetDefinitionProblem>

}

/**
 * One part of the checks of the [WidgetDefinitionValidationService]. Being a Spring component is
 * the whole registration.
 *
 * The parts are split by what they need: the query is checked where the GraphQL schema is, and
 * the view where the blocks are.
 */
interface WidgetDefinitionValidator {

    /**
     * Problems of the [content] this validator looks for, none when it finds nothing wrong.
     */
    fun validate(content: WidgetDefinitionContent): List<WidgetDefinitionProblem>

}
