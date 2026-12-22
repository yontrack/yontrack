package net.nemerosa.ontrack.json

class JsonMissingFieldException(field: String) : RuntimeException("Required field missing: $field")
