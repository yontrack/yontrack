package net.nemerosa.ontrack.model.exceptions

class ExpressionNotStringException(expression: String) :
    InputException("Expression does not resolve into a string: $expression")
