package net.nemerosa.ontrack.graphql.actuator

import graphql.schema.idl.SchemaPrinter
import org.springframework.boot.actuate.endpoint.annotation.Endpoint
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation
import org.springframework.graphql.execution.GraphQlSource
import org.springframework.stereotype.Component


@Component
@Endpoint(id = "graphql")
class SchemaActuatorController(
    private val graphQlSource: GraphQlSource,
) {

    // UTF-8 explicitly: without a charset, the schema is written in ISO-8859-1, and every character outside
    // it - the `—` of some descriptions - becomes `?`
    @ReadOperation(produces = ["application/graphql-schema;charset=UTF-8", "text/plain;charset=UTF-8"])
    fun schemaDsl(): String {
        val schema = graphQlSource.schema()
        val printer = SchemaPrinter(
            SchemaPrinter.Options.defaultOptions()
                .includeScalarTypes(true)
                .includeSchemaDefinition(true)
        )
        return printer.print(schema)
    }

}