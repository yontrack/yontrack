package net.nemerosa.ontrack.model.exceptions

class ExpressionCompilationException(expression: String, message: String) :
    InputException("Expression \"$expression\" cannot be compiled:$message")
