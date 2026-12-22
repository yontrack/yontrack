package net.nemerosa.ontrack.model.annotations

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
annotation class APIMethod(
    val value: String,
    val description: String = "",
)
