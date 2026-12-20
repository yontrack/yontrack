package net.nemerosa.ontrack.model.security

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.model.structure.ID
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A user narrowed to read-only, without any token: same account, same grants, intersected with the
 * [read-only token policy][ReadOnlyTokenPolicy].
 */
class ReadOnlyStatusTest {

    private val person = Account(
        id = ID.of(1),
        fullName = "Damien",
        email = "damien@example.com",
        role = SecurityRole.USER,
    )

    private val adminRole = GlobalRole(
        id = Roles.GLOBAL_ADMINISTRATOR,
        name = "Administrator",
        description = "",
        globalFunctions = RolesService.defaultGlobalFunctions.toSet(),
        projectFunctions = RolesService.defaultProjectFunctions.toSet(),
    )

    private fun user(readOnly: ReadOnlyStatus? = null) = AccountAuthenticatedUser(
        account = person,
        authorisations = Authorisations().withGlobalRole(adminRole),
        groups = emptyList(),
        assignedGroups = emptyList(),
        mappedGroups = emptyList(),
        idpGroups = emptyList(),
        readOnly = readOnly,
    )

    @Test
    fun `A narrowed user keeps its account and is narrowed by the policy, without a token`() {
        val user = user().narrowed()
        assertEquals(person, user.account)
        assertEquals(ReadOnlyStatus.NARROWED, user.readOnly)
        assertNull(user.readOnlyTokenName, "No token")
        assertTrue(user.isGranted(ProjectList::class.java))
        assertTrue(user.isGranted(1, ProjectView::class.java))
        assertFalse(user.isGranted(ProjectCreation::class.java))
        assertFalse(user.isGranted(1, BuildCreate::class.java))
        assertFalse(user.isGranted(1, ProjectEdit::class.java))
    }

    @Test
    fun `Narrowing never widens what the user could read`() {
        val user = AccountAuthenticatedUser(
            account = person,
            authorisations = Authorisations.none(),
            groups = emptyList(),
            assignedGroups = emptyList(),
            mappedGroups = emptyList(),
            idpGroups = emptyList(),
        ).narrowed()
        assertFalse(user.isGranted(ProjectList::class.java))
        assertFalse(user.isGranted(1, ProjectView::class.java))
    }

    @Test
    fun `Narrowing a read-only token keeps the token`() {
        val user = user(readOnly = ReadOnlyStatus.token("ro"))
        assertSame(user, user.narrowed())
        assertEquals("ro", user.narrowed().readOnlyTokenName)
    }

    @Test
    fun `A user who is not narrowed is not read-only`() {
        val user = user()
        assertNull(user.readOnly)
        assertNull(user.readOnlyTokenName)
        assertTrue(user.isGranted(1, BuildCreate::class.java))
    }

    @Test
    fun `The administrator run from a narrowed user stays read-only, and holds every function`() {
        val admin = RunAsAuthenticatedUser.runAsUser(user().narrowed())
        assertEquals(ReadOnlyStatus.NARROWED, admin.readOnly)
        assertTrue(admin.isGranted(ProjectCreation::class.java))
    }

    @Test
    fun `The administrator run from a read-only token keeps its name`() {
        val admin = RunAsAuthenticatedUser.runAsUser(user(readOnly = ReadOnlyStatus.token("ro")))
        assertEquals("ro", admin.readOnlyTokenName)
    }

    @Test
    fun `Refusals to a narrowed user say why, without naming a token`() {
        assertEquals(
            "read-only context may not run a mutation",
            ReadOnlyTokenException.mutation(ReadOnlyStatus.NARROWED).message,
        )
        assertEquals(
            "read-only context may not use BuildCreate",
            ReadOnlyTokenException.function(ReadOnlyStatus.NARROWED, BuildCreate::class.java).message,
        )
        assertEquals(
            "read-only token 'x' may not run a mutation",
            ReadOnlyTokenException.mutation(ReadOnlyStatus.token("x")).message,
        )
    }

    @Test
    fun `JSON round trip`() {
        assertEquals(ReadOnlyStatus.NARROWED, ReadOnlyStatus.NARROWED.asJson().parse<ReadOnlyStatus>())
        assertEquals(ReadOnlyStatus.token("ro"), ReadOnlyStatus.token("ro").asJson().parse<ReadOnlyStatus>())
    }
}
