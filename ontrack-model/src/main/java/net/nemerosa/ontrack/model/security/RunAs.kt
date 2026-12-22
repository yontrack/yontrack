package net.nemerosa.ontrack.model.security

import java.util.function.Supplier

/**
 * Interface used by the [SecurityService] to allow
 * services to run with additional authorizations.
 */
interface RunAs {

    fun with(fn: Class<out GlobalFunction>): RunAs

    fun <T> runFor(call: Supplier<T>): Supplier<T>
}
