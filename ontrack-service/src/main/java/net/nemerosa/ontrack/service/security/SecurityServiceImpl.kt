package net.nemerosa.ontrack.service.security

import net.nemerosa.ontrack.model.security.*
import net.nemerosa.ontrack.model.structure.Signature
import net.nemerosa.ontrack.model.structure.SignatureActor
import net.nemerosa.ontrack.model.structure.Signature.Companion.anonymous
import net.nemerosa.ontrack.model.structure.Signature.Companion.of
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.context.SecurityContext
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.context.SecurityContextImpl
import org.springframework.stereotype.Component

@Component
class SecurityServiceImpl : SecurityService {

    override fun checkAuthenticated() {
        if (!isLogged) {
            throw AccessDeniedException("Authentication is required.")
        }
    }

    override fun checkGlobalFunction(fn: Class<out GlobalFunction>) {
        checkAgentPolicy(fn)
        checkReadOnlyToken(fn)
        if (!isGlobalFunctionGranted(fn)) {
            throw AccessDeniedException("Global function '${fn.simpleName}' is not granted.")
        }
    }

    override fun isGlobalFunctionGranted(fn: Class<out GlobalFunction>): Boolean {
        // Gets the user
        val user = currentUser
        // Checks
        return user != null && user.isGranted(fn)
    }

    override fun checkProjectFunction(projectId: Int, fn: Class<out ProjectFunction>) {
        checkAgentPolicy(fn)
        checkReadOnlyToken(fn)
        if (!isProjectFunctionGranted(projectId, fn)) {
            throw AccessDeniedException(String.format("Project function '%s' is not granted", fn.simpleName))
        }
    }

    override fun isProjectFunctionGranted(projectId: Int, fn: Class<out ProjectFunction>): Boolean {
        // Gets the user
        val user = currentUser
        // Checks
        return user != null && user.isGranted(projectId, fn)
    }

    /**
     * A function the agent policy refuses is refused with a message saying so, never a bare 403.
     */
    private fun checkAgentPolicy(fn: Class<*>) {
        val user = currentUser
        if (user is AccountAuthenticatedUser && !user.isAllowedByAgentPolicy(fn)) {
            throw AgentPolicyException.function(user.account, fn)
        }
    }

    /**
     * A function the read-only token policy refuses is refused with a message saying so, never a bare 403.
     *
     * Only on the principal of the call: the reads rely on `asAdmin`, where the policy does not apply.
     */
    private fun checkReadOnlyToken(fn: Class<*>) {
        val readOnly = (currentUser as? AccountAuthenticatedUser)?.readOnly
        if (readOnly != null && !ReadOnlyTokenPolicy.isGranted(fn)) {
            throw ReadOnlyTokenException.function(readOnly, fn)
        }
    }

    override val currentUser: AuthenticatedUser?
        get() {
            val context = SecurityContextHolder.getContext()
            val authentication = context.authentication
            return if (authentication != null && authentication.isAuthenticated && authentication.principal is AuthenticatedUser) {
                authentication.principal as AuthenticatedUser
            } else {
                null
            }
        }

    override val currentSignature: Signature
        get() {
            val authenticatedUser = currentUser
            return authenticatedUser
                ?.name
                ?.let { of(it).withActor(SignatureActor.of(currentActor)) }
                ?: anonymous()
        }

    override val currentActor: Actor?
        get() {
            val authentication = SecurityContextHolder.getContext().authentication
            return when {
                authentication == null || !authentication.isAuthenticated -> null
                authentication is AuthenticatedUserAuthentication -> authentication.actor
                else -> (authentication.principal as? AuthenticatedUser)?.let { Actor.degraded(it.name) }
            }
        }

    override fun <T> runAsAdmin(supplier: () -> T): () -> T = runAsAdmin(null, supplier)

    override fun <T> runAsAdmin(reason: String?, supplier: () -> T): () -> T {
        // Gets the current account (if any)
        val account = currentUser
        // The system acts on behalf of the current actor (if any)
        val actor = currentActor.runAs(reason)
        // Creates a temporary admin context
        val adminContext = SecurityContextImpl(RunAsAuthenticatedUser.authentication(account, actor))
        // Returns a callable that sets the context before running the target callable
        return withSecurityContext(supplier, adminContext)
    }

    override fun <T> asAdmin(supplier: () -> T): T = runAsAdmin(supplier)()

    override fun <T> asAdmin(reason: String, supplier: () -> T): T = runAsAdmin(reason, supplier)()

    override fun <T> asReadOnly(code: () -> T): T {
        val authentication = SecurityContextHolder.getContext().authentication
        val user = narrowable(currentUser)
            ?: throw AccessDeniedException("There is no user to narrow to read-only.")
        val actor = currentActor
            ?: throw AccessDeniedException("There is no user to narrow to read-only.")
        val narrowed = AuthenticatedUserAuthentication(
            authenticatedUser = user.narrowed(),
            authorities = authentication?.authorities ?: emptyList(),
            actor = actor,
        )
        return withSecurityContext(code, SecurityContextImpl(narrowed))()
    }

    /**
     * The user to narrow: the current user, or, inside `asAdmin`, the user it was entered from.
     * None for the system, nor when nobody is authenticated.
     */
    private tailrec fun narrowable(user: AuthenticatedUser?): AccountAuthenticatedUser? = when (user) {
        is AccountAuthenticatedUser -> user
        is RunAsAuthenticatedUser -> narrowable(user.authenticatedUser)
        else -> null
    }

    override fun <T, R> runner(fn: (T) -> R): (T) -> R {
        // Current context
        val context = SecurityContextHolder.getContext()
        // Uses it
        return withSecurityContext(fn, context)
    }

    private fun <T, R> withSecurityContext(fn: (T) -> R, context: SecurityContext): (T) -> R {
        return { input: T ->
            val oldContext = SecurityContextHolder.getContext()
            try {
                SecurityContextHolder.setContext(context)
                // Result
                fn(input)
            } finally {
                SecurityContextHolder.setContext(oldContext)
            }
        }
    }

    protected fun <T> withSecurityContext(supplier: () -> T, context: SecurityContext?): () -> T {
        // Returns a callable that sets the context before running the target callable
        return {
            val oldContext = SecurityContextHolder.getContext()
            try {
                SecurityContextHolder.setContext(context ?: SecurityContextHolder.createEmptyContext())
                // Result
                supplier()
            } finally {
                SecurityContextHolder.setContext(oldContext)
            }
        }
    }
}