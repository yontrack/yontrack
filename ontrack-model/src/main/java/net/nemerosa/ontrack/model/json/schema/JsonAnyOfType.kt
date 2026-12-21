package net.nemerosa.ontrack.model.json.schema

/**
 * A value matching any of the given types, for example a short string form and a full object form.
 */
class JsonAnyOfType(
    val anyOf: List<JsonType>,
) : AbstractJsonType()
