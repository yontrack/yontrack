package net.nemerosa.ontrack.json

import tools.jackson.databind.JsonNode

interface JsonBuilder<J : JsonNode> {

    fun end(): J

}
