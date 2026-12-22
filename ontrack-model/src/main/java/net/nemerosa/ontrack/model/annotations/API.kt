package net.nemerosa.ontrack.model.annotations

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
annotation class API(
    val value: String,
    val description: String = "",
)
