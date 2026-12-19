/**
 * The configurable widget: the one widget which displays a published widget definition. Its
 * configuration on a dashboard is `{definition, variables}`: the ID of the definition, and the
 * value of each of its variables by the name of the variable (`ConfigurableWidgetConfig` on the
 * backend).
 *
 * Everything here is pure, and takes whatever was stored without failing.
 */

/**
 * Key of the configurable widget: `ConfigurableWidget.KEY` on the backend.
 */
export const CONFIGURABLE_WIDGET_KEY = "home/Configurable"

const DEFAULT_HEIGHT = 20

/**
 * The parts of the value of an entity, by type of variable. Such a value is stored by name.
 */
const ENTITY_PARTS = {
    PROJECT: ['project'],
    BRANCH: ['project', 'branch'],
    PROMOTION_LEVEL: ['project', 'branch', 'name'],
    VALIDATION_STAMP: ['project', 'branch', 'name'],
}

/**
 * What a value of each type is called in a notice.
 */
const TYPE_NAMES = {
    STRING: "a text",
    NUMBER: "a number",
    BOOLEAN: "a boolean",
    CHOICE: "one of its choices",
    PROJECT: "a project",
    BRANCH: "a branch",
    PROMOTION_LEVEL: "a promotion level",
    VALIDATION_STAMP: "a validation stamp",
}

const isObject = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

const hasOwn = (object, name) => isObject(object) && Object.prototype.hasOwnProperty.call(object, name)

const noValue = (value) => value === null || value === undefined

const isName = (value) => typeof value === 'string' && value !== ''

/**
 * The parts of the value of an entity variable, `undefined` for any other type.
 */
export const entityParts = (type) => ENTITY_PARTS[type]

/**
 * Is this value one of the type of the variable? No value is not.
 */
export function isValueOfType(variable, value) {
    switch (variable.type) {
        case 'STRING':
            return typeof value === 'string'
        case 'NUMBER':
            return typeof value === 'number' && Number.isFinite(value)
        case 'BOOLEAN':
            return typeof value === 'boolean'
        case 'CHOICE':
            return typeof value === 'string' && (variable.choices ?? []).includes(value)
        default: {
            const parts = entityParts(variable.type)
            return !!parts && isObject(value) && parts.every(part => isName(value[part]))
        }
    }
}

/**
 * A published definition, as a widget which can be added to a dashboard: the configurable widget,
 * configured with the definition and the defaults of its variables.
 *
 * @param definition Widget definition: `{id, name, description, variables}`
 * @param configurableWidget The configurable widget, as `dashboardWidgets` lists it
 */
export function definitionAsWidget(definition, configurableWidget) {
    const variables = {}
    ;(definition.variables ?? []).forEach(variable => {
        variables[variable.name] = variable.default ?? null
    })
    return {
        key: CONFIGURABLE_WIDGET_KEY,
        name: definition.name,
        description: definition.description,
        definitionId: definition.id,
        preferredHeight: configurableWidget?.preferredHeight ?? DEFAULT_HEIGHT,
        defaultConfig: {
            definition: definition.id,
            variables,
        },
    }
}

/**
 * Checks the values of a cell against the variables of its definition, which may have changed
 * since the cell was configured: a variable added, removed, or of another type.
 *
 * @param variables Variables of the definition
 * @param values Values of the cell, by name of variable
 * @return What no longer matches, as texts for the user. Empty when the query can run.
 */
export function checkVariableValues(variables, values) {
    const declared = variables ?? []
    const problems = []
    declared.forEach(variable => {
        if (!hasOwn(values, variable.name)) {
            problems.push(`The variable "${variable.label}" was added to the definition.`)
        } else {
            const value = values[variable.name]
            if (noValue(value)) {
                if (variable.required) {
                    problems.push(`The variable "${variable.label}" needs a value.`)
                }
            } else if (!isValueOfType(variable, value)) {
                problems.push(`The value of "${variable.label}" is not ${TYPE_NAMES[variable.type] ?? "of a known type"}.`)
            }
        }
    })
    if (isObject(values)) {
        Object.keys(values)
            .filter(name => !declared.some(variable => variable.name === name))
            .forEach(name => {
                problems.push(`The value "${name}" is not a variable of the definition any longer.`)
            })
    }
    return problems
}

/**
 * The variables of the GraphQL query: a value under the name of its variable, and each part of an
 * entity under the name the targets of its variable give.
 *
 * @param variables Variables of the definition
 * @param values Values of the cell, by name of variable
 */
export function graphQLVariables(variables, values) {
    const result = {}
    ;(variables ?? []).forEach(variable => {
        const value = hasOwn(values, variable.name) ? values[variable.name] : null
        const parts = entityParts(variable.type)
        if (parts) {
            parts.forEach(part => {
                const target = variable.targets?.[part]
                if (target) {
                    result[target] = (isObject(value) ? value[part] : null) ?? null
                }
            })
        } else {
            result[variable.name] = value ?? null
        }
    })
    return result
}

/**
 * The value the form of a cell starts from, for a variable: the stored one, the default of a
 * variable the cell has no value for, and nothing for a value which is not of the type of the
 * variable any longer.
 */
export function formValue(variable, values) {
    const value = hasOwn(values, variable.name) ? values[variable.name] : variable.default
    return isValueOfType(variable, value) ? value : undefined
}

/**
 * The value to store for a variable, from what its input gave: `null` for no value.
 */
export function storedValue(variable, value) {
    if (variable.type === 'BOOLEAN') return value === true
    if (variable.type === 'STRING' && value === '') return null
    const parts = entityParts(variable.type)
    if (parts) {
        if (!isValueOfType(variable, value)) return null
        return Object.fromEntries(parts.map(part => [part, value[part]]))
    }
    return value ?? null
}

/**
 * Validates what the input of a variable gave.
 *
 * @return The message of the error, `null` when the value is accepted
 */
export function validateVariableValue(variable, value) {
    const parts = entityParts(variable.type)
    if (parts && isObject(value)) {
        const selected = parts.filter(part => isName(value[part])).length
        if (selected > 0 && selected < parts.length) {
            return `${variable.label} is not completely selected.`
        }
    }
    if (variable.required && noValue(storedValue(variable, value))) {
        return `${variable.label} is required.`
    }
    return null
}

/**
 * The widget which places a published definition on a dashboard, under the widgets it already
 * has: what "Add a widget" does with a definition, for a definition which was just published by
 * the designer.
 *
 * @param definition Widget definition: `{id, name, description, state, variables}`
 * @param dashboardWidgets The widgets as `dashboardWidgets` lists them: `{key, preferredHeight}`
 * @param widgets The widgets of the dashboard, with their `layout`
 * @param uuid UUID of the new widget
 * @return The widget `{uuid, key, config, layout}`, `null` when the definition cannot be placed:
 * there is none, or it is a draft
 */
export function placedDefinitionWidget({definition, dashboardWidgets, widgets, uuid}) {
    if (!definition || definition.state !== 'PUBLISHED') return null
    const configurableWidget = (dashboardWidgets ?? []).find(it => it.key === CONFIGURABLE_WIDGET_KEY)
    const widgetDef = definitionAsWidget(definition, configurableWidget)
    const bottom = (widgets ?? []).reduce(
        (max, widget) => Math.max(max, (widget.layout?.y ?? 0) + (widget.layout?.h ?? 0)),
        -1
    )
    return {
        uuid,
        key: widgetDef.key,
        config: widgetDef.defaultConfig,
        layout: {x: 0, y: bottom + 1, w: 12, h: widgetDef.preferredHeight},
    }
}
