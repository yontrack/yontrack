package net.nemerosa.ontrack.kdsl.spec.settings

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseInto
import net.nemerosa.ontrack.kdsl.connector.Connected
import net.nemerosa.ontrack.kdsl.connector.Connector
import net.nemerosa.ontrack.kdsl.connector.graphql.convert
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.SaveSettingsMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.SettingsByIdQuery
import net.nemerosa.ontrack.kdsl.connector.graphqlConnector
import net.nemerosa.ontrack.kdsl.connector.parseInto
import kotlin.reflect.KClass

class SettingsInterface<T : Any>(
    connector: Connector,
    val id: String,
    val type: KClass<T>,
) : Connected(connector) {

    /**
     * Gets the settings through the REST API, for the administrators only.
     *
     * Needs `/rest` routed to the backend, which an instance deployed by the chart does not do -
     * there, use [read] and [save], which go through `/graphql`.
     */
    fun get(): T {
        return connector.get("/rest/settings/$id")
            .body.parseInto(type)
    }

    /**
     * Reads the settings through the GraphQL `settingsById` query, which applies the read rule of
     * the settings themselves - unlike [get], whose REST endpoint is for the administrators only.
     */
    fun read(): T =
        graphqlConnector.query(SettingsByIdQuery(id))
            ?.settings?.settingsById?.values?.parseInto(type)
            ?: error("Settings not found: $id")

    /**
     * Saves the settings through the GraphQL `saveSettings` mutation - unlike [set], reachable
     * wherever `/graphql` is, such as an instance deployed by the chart.
     */
    fun save(value: T) {
        graphqlConnector.mutate(SaveSettingsMutation(id, value.asJson())) {
            it?.saveSettings?.payloadInterfaceUserErrors?.convert()
        }
    }

    /**
     * Saves the settings through the REST API, for the administrators only - see [get] for
     * where it is reachable, and [save] for the GraphQL alternative.
     */
    fun set(value: T) {
        connector.put("/rest/settings/$id", body = value)
    }

    fun with(update: (T) -> T, code: () -> Unit) {
        val old = get()
        try {
            set(update(old))
            code()
        } finally {
            set(old)
        }
    }

}
