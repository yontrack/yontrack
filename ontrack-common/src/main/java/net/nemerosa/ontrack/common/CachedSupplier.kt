package net.nemerosa.ontrack.common

import java.util.function.Supplier

open class CachedSupplier<T> protected constructor(
    private val inner: Supplier<T>,
) : Supplier<T> {

    private var result: T? = null

    override fun get(): T {
        if (result == null) {
            result = inner.get()
        }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    companion object {
        fun <T> of(inner: Supplier<T>): CachedSupplier<T> = CachedSupplier(inner)
    }
}
