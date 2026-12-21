package net.nemerosa.ontrack.extension.ai.tool.core

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.extension.general.ReleaseProperty
import net.nemerosa.ontrack.extension.general.ReleasePropertyType
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.security.ProjectView
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.NameDescription
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.support.OntrackConfigProperties
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.JsonNode
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The core tools of the assistant, called directly, as the engine calls them: as a user narrowed to
 * read-only.
 */
class CoreAIToolsIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var searchSchema: GraphQLSearchSchemaAITool

    @Autowired
    private lateinit var describeType: GraphQLDescribeTypeAITool

    @Autowired
    private lateinit var runQuery: GraphQLRunQueryAITool

    @Autowired
    private lateinit var lookupEntity: EntityLookupAITool

    @Autowired
    private lateinit var aiConfigProperties: AIConfigProperties

    private fun input(vararg pairs: Pair<String, Any?>): JsonNode = mapOf(*pairs).asJson()

    /**
     * Runs the [code] as a user seeing all the projects, narrowed to read-only like in a turn.
     */
    private fun <T> asReadOnlyUser(code: () -> T): T = asUser { securityService.asReadOnly(code) }

    /**
     * Random name sharing nothing with another one, so that a partial search on one cannot match the other
     */
    private fun disjointName() = "r" + UUID.randomUUID().toString().replace("-", "").take(15)

    /**
     * IDs of the entities of a [type] matched by the lookup of a [name], as a read-only user
     */
    private fun lookupIds(type: String, name: String): List<Int> =
        asReadOnlyUser { lookupEntity.execute(input("type" to type, "name" to name)) }
            .path("matches").values().map { it.path("id").asInt() }

    /**
     * Sets the display name of the build, through its release property
     */
    private fun Build.release(value: String) {
        setProperty(this, ReleasePropertyType::class.java, ReleaseProperty(value))
    }

    // Search the schema

    @Test
    fun `Searching the schema finds the types and the fields by name`() {
        val result = searchSchema.execute(input("query" to "promotion level"))
        val matches = result.path("matches")
        assertTrue(matches.size() > 0)
        assertTrue(
            matches.any { it.path("type").asString() == "PromotionLevel" && !it.has("field") },
            "The PromotionLevel type is found",
        )
        assertEquals("OBJECT", matches.first { it.path("type").asString() == "PromotionLevel" && !it.has("field") }.path("kind").asString())
        assertEquals("PromotionLevel", matches.first().path("type").asString(), "Exact name first")
        val fields = searchSchema.execute(input("query" to "promotionLevels", "limit" to 50)).path("matches")
        assertTrue(
            fields.any { it.path("type").asString() == "Branch" && it.path("field").asString() == "promotionLevels" },
            "The Branch.promotionLevels field is found",
        )
    }

    @Test
    fun `Searching the schema caps the number of matches`() {
        val result = searchSchema.execute(input("query" to "project", "limit" to 3))
        assertEquals(3, result.path("matches").size())
        assertTrue(result.path("total").asInt() > 3)
        assertTrue(result.path("capped").asBoolean())
    }

    @Test
    fun `Searching the schema flags the deprecated fields`() {
        val result = searchSchema.execute(input("query" to "globalRole", "limit" to 50))
        val deprecated = result.path("matches").first {
            it.path("type").asString() == "Account" && it.path("field").asString() == "globalRole"
        }
        assertTrue(deprecated.path("deprecated").asString().startsWith("Removed in V7."))
        val current = result.path("matches").first {
            it.path("type").asString() == "Account" && it.path("field").asString() == "globalRoles"
        }
        assertFalse(current.has("deprecated"))
    }

    @Test
    fun `Searching the schema for nothing known returns no match`() {
        val result = searchSchema.execute(input("query" to "zzqqxxnothing"))
        assertEquals(0, result.path("matches").size())
        assertEquals(0, result.path("total").asInt())
    }

    // Describe a type

    @Test
    fun `Describing a type gives its fields, arguments and deprecations`() {
        val result = describeType.execute(input("type" to "Account"))
        assertEquals("Account", result.path("name").asString())
        assertEquals("OBJECT", result.path("kind").asString())
        val fields = result.path("fields")
        val globalRole = fields.first { it.path("name").asString() == "globalRole" }
        assertEquals("GlobalRole", globalRole.path("type").asString())
        assertTrue(globalRole.path("deprecated").asString().startsWith("Removed in V7."))
        val email = fields.first { it.path("name").asString() == "email" }
        assertEquals("String!", email.path("type").asString())
        assertFalse(email.has("deprecated"))
    }

    @Test
    fun `Describing a type gives the arguments of its fields`() {
        val result = describeType.execute(input("type" to "Project", "limit" to 200))
        val branches = result.path("fields").first { it.path("name").asString() == "branches" }
        assertTrue(branches.path("type").asString().contains("Branch"))
        assertTrue(branches.path("arguments").any { it.path("name").asString() == "name" })
    }

    @Test
    fun `Describing the Query type is paged`() {
        val first = describeType.execute(input("type" to "Query", "limit" to 5))
        assertEquals(5, first.path("fields").size())
        val total = first.path("totalFields").asInt()
        assertTrue(total > 5)
        assertEquals(5, first.path("nextOffset").asInt())
        val second = describeType.execute(input("type" to "Query", "offset" to 5, "limit" to 5))
        assertEquals(5, second.path("offset").asInt())
        assertTrue(
            first.path("fields").values().map { it.path("name").asString() }
                .intersect(second.path("fields").values().map { it.path("name").asString() }.toSet())
                .isEmpty(),
            "Pages do not overlap",
        )
        val last = describeType.execute(input("type" to "Query", "offset" to total - 1, "limit" to 5))
        assertEquals(1, last.path("fields").size())
        assertFalse(last.has("nextOffset"))
    }

    @Test
    fun `Describing an enum gives its values`() {
        val result = describeType.execute(input("type" to "ProjectEntityType"))
        assertEquals("ENUM", result.path("kind").asString())
        assertTrue(result.path("enumValues").any { it.path("name").asString() == "BUILD" })
    }

    @Test
    fun `Describing an input type gives its fields`() {
        val result = describeType.execute(input("type" to "CreateProjectInput"))
        assertEquals("INPUT_OBJECT", result.path("kind").asString())
        assertTrue(result.path("inputFields").any { it.path("name").asString() == "name" })
    }

    @Test
    fun `Describing a type accepts a wrapped type and any case`() {
        assertEquals("Project", describeType.execute(input("type" to "[Project!]!")).path("name").asString())
        assertEquals("Project", describeType.execute(input("type" to "project")).path("name").asString())
    }

    @Test
    fun `Describing an unknown type fails with similar names`() {
        val ex = assertThrows<AIToolException> {
            describeType.execute(input("type" to "Projet"))
        }
        assertTrue(ex.message!!.contains("No type named `Projet`"), ex.message)
        assertTrue(ex.message!!.contains("Project"), ex.message)
    }

    // Run a query

    @Test
    fun `Running a query returns its data`() {
        val project = asAdmin { project() }
        val result = asReadOnlyUser {
            runQuery.execute(
                input(
                    "query" to "query P(\$name: String!) { projects(name: \$name) { id name } }",
                    "variables" to mapOf("name" to project.name),
                )
            )
        }
        assertEquals(project.name, result.path("data").path("projects").first().path("name").asString())
        assertFalse(result.has("errors"))
        assertFalse(result.has("truncated"))
    }

    @Test
    fun `Running a query returns only what the user may see`() = withNoGrantViewToAll {
        val prefix = uid("p")
        val seen = asAdmin { project(NameDescription.nd("$prefix-seen", "")) }
        val hidden = asAdmin { project(NameDescription.nd("$prefix-hidden", "")) }
        val query = input("query" to "{ projects { name } }")
        fun names(result: JsonNode) = result.path("data").path("projects").values().map { it.path("name").asString() }
            .filter { it.startsWith(prefix) }.toSet()

        val forViewer = asUser().withView(seen).call {
            securityService.asReadOnly { runQuery.execute(query) }
        }
        assertEquals(setOf(seen.name), names(forViewer))

        val forOther = asUser().withView(hidden).call {
            securityService.asReadOnly { runQuery.execute(query) }
        }
        assertEquals(setOf(hidden.name), names(forOther))
    }

    @Test
    fun `A mutation is refused before it runs`() {
        val name = uid("p")
        val ex = assertThrows<AIToolException> {
            asReadOnlyUser {
                runQuery.execute(
                    input("query" to """mutation { createProject(input: {name: "$name"}) { errors { message } } }""")
                )
            }
        }
        assertTrue(ex.message!!.contains("Only queries"), ex.message)
        assertNull(asAdmin { structureService.findProjectByName(name).orElse(null) })
    }

    @Test
    fun `A mutation next to a query is refused`() {
        assertThrows<AIToolException> {
            asReadOnlyUser {
                runQuery.execute(
                    input(
                        "query" to """query Q { projects { name } } mutation M { createProject(input: {name: "x"}) { errors { message } } }""",
                        "operationName" to "Q",
                    )
                )
            }
        }
    }

    @Test
    fun `A subscription is refused`() {
        assertThrows<AIToolException> {
            asReadOnlyUser {
                runQuery.execute(input("query" to "subscription { anything }"))
            }
        }
    }

    @Test
    fun `A query which does not parse returns the syntax error`() {
        val result = asReadOnlyUser { runQuery.execute(input("query" to "{ projects { name ")) }
        assertTrue(result.path("errors").size() > 0)
        assertNull(result.get("data")?.takeIf { !it.isNull })
    }

    @Test
    fun `GraphQL errors are returned as they are`() {
        val result = asReadOnlyUser { runQuery.execute(input("query" to "{ projects { notAField } }")) }
        val error = result.path("errors").first()
        assertTrue(error.path("message").asString().contains("notAField"), error.toString())
    }

    @Test
    fun `The limits of the GraphQL queries apply`() {
        val saved = ontrackConfigProperties.graphql.limits
        ontrackConfigProperties.graphql.limits = OntrackConfigProperties.GraphQLLimitsProperties().apply { maxDepth = 3 }
        try {
            val result = asReadOnlyUser {
                runQuery.execute(input("query" to "{ projects { branches { project { name } } } }"))
            }
            assertEquals(
                "The query has a depth of 4, more than the 3 allowed (ontrack.config.graphql.limits.max-depth).",
                result.path("errors").first().path("message").asString(),
            )
        } finally {
            ontrackConfigProperties.graphql.limits = saved
        }
    }

    @Test
    fun `The aliases limit applies`() {
        val aliases = (0..ontrackConfigProperties.graphql.limits.maxAliases).joinToString(" ") { "a$it: __typename" }
        val result = asReadOnlyUser { runQuery.execute(input("query" to "{ $aliases }")) }
        assertTrue(result.path("errors").first().path("message").asString().contains("aliases"))
    }

    @Test
    fun `A result larger than the cap is truncated, with a flag`() {
        val prefix = uid("p")
        asAdmin { repeat(30) { project(NameDescription.nd("$prefix-$it", "x".repeat(100))) } }
        val saved = aiConfigProperties.toolResultMaxSize
        aiConfigProperties.toolResultMaxSize = 2000
        try {
            val result = asReadOnlyUser {
                runQuery.execute(input("query" to "{ projects { name description } }"))
            }
            assertTrue(result.toString().length <= 2000, "Fits in the cap")
            assertTrue(result.path("truncated").asBoolean())
            assertTrue(result.path("truncation").asString().isNotBlank())
            assertTrue(result.path("data").path("projects").size() > 0)
        } finally {
            aiConfigProperties.toolResultMaxSize = saved
        }
    }

    // Look up an entity

    @Test
    fun `Looking up a project by a partial name`() {
        val token = uid("lk")
        val project = asAdmin { project(NameDescription.nd("$token-service", "The service")) }
        val result = asReadOnlyUser {
            lookupEntity.execute(input("type" to "PROJECT", "name" to "$token-serv"))
        }
        val match = result.path("matches").first()
        assertEquals(project.id(), match.path("id").asInt())
        assertEquals(project.name, match.path("name").asString())
        assertEquals("The service", match.path("description").asString())
    }

    @Test
    fun `Looking up a project by its exact name`() {
        val project = asAdmin { project() }
        val result = asReadOnlyUser {
            lookupEntity.execute(input("type" to "PROJECT", "name" to project.name))
        }
        val match = result.path("matches").first()
        assertEquals(project.id(), match.path("id").asInt())
        assertTrue(match.path("exact").asBoolean())
        assertEquals(1, result.path("matches").count { it.path("id").asInt() == project.id() }, "No duplicate")
    }

    @Test
    fun `Looking up a project hidden to the user finds nothing`() = withNoGrantViewToAll {
        val project = asAdmin { project() }
        val result = asUser().call {
            securityService.asReadOnly {
                lookupEntity.execute(input("type" to "PROJECT", "name" to project.name))
            }
        }
        assertEquals(0, result.path("matches").size())
    }

    @Test
    fun `Looking up a project hidden to the user by a partial name finds nothing`() = withNoGrantViewToAll {
        val token = uid("lk")
        asAdmin { project(NameDescription.nd("$token-hidden", "")) }
        val result = asUser().call {
            securityService.asReadOnly {
                lookupEntity.execute(input("type" to "PROJECT", "name" to "$token-hid"))
            }
        }
        assertEquals(0, result.path("matches").size())
    }

    @Test
    fun `Looking up a branch by a partial name, in a project`() {
        val token = uid("lk")
        asAdmin {
            project {
                val branch = branch("$token-release-1.0")
                project { branch("$token-release-1.0") } // Same name, other project
                val result = asReadOnlyUser {
                    lookupEntity.execute(input("type" to "BRANCH", "name" to "$token-release", "project" to name))
                }
                val matches = result.path("matches")
                assertEquals(1, matches.size())
                assertEquals(branch.id(), matches.first().path("id").asInt())
                assertEquals(name, matches.first().path("project").asString())
            }
        }
    }

    @Test
    fun `Looking up a build by name`() {
        asAdmin {
            project {
                branch {
                    val build = build("1.2.3")
                    val result = asReadOnlyUser {
                        lookupEntity.execute(
                            input("type" to "BUILD", "name" to "1.2.3", "project" to project.name, "branch" to name)
                        )
                    }
                    val match = result.path("matches").first()
                    assertEquals(build.id(), match.path("id").asInt())
                    assertTrue(match.path("exact").asBoolean())
                    assertEquals(name, match.path("branch").asString())
                }
            }
        }
    }

    @Test
    fun `Looking up a project by a partial name ignores the case`() {
        val token = uid("lk")
        val project = asAdmin { project(NameDescription.nd("$token-Service", "")) }
        assertEquals(listOf(project.id()), lookupIds("PROJECT", "$token-SERV".lowercase()))
    }

    @Test
    fun `Looking up a branch by a partial name, across the projects`() {
        val token = uid("lk")
        val (first, second) = asAdmin {
            project<Branch> { branch("$token-release-1.0") } to project<Branch> { branch("$token-release-2.0") }
        }
        assertEquals(setOf(first.id(), second.id()), lookupIds("BRANCH", "$token-release").toSet())
    }

    @Test
    fun `Looking up a build by a partial name`() {
        val token = uid("lk")
        val build = asAdmin { project<Build> { branch<Build> { build("$token-build-42") } } }
        val result = asReadOnlyUser {
            lookupEntity.execute(input("type" to "BUILD", "name" to "$token-build"))
        }
        val matches = result.path("matches")
        assertEquals(listOf(build.id()), matches.values().map { it.path("id").asInt() })
        assertFalse(matches.first().path("exact").asBoolean())
    }

    @Test
    fun `Looking up a build by a partial display name`() {
        val token = uid("lk")
        val build = asAdmin {
            project<Build> { branch<Build> { build("1").apply { release("$token-release-1.0.0") } } }
        }
        val result = asReadOnlyUser {
            lookupEntity.execute(input("type" to "BUILD", "name" to "$token-release"))
        }
        val match = result.path("matches").first()
        assertEquals(build.id(), match.path("id").asInt())
        assertEquals("1", match.path("name").asString())
        assertEquals("$token-release-1.0.0", match.path("displayName").asString())
    }

    @Test
    fun `Looking up a build by its exact display name`() {
        val token = uid("lk")
        val build = asAdmin {
            project<Build> { branch<Build> { build("1").apply { release("$token-1.0.0") } } }
        }
        val result = asReadOnlyUser {
            lookupEntity.execute(input("type" to "BUILD", "name" to "$token-1.0.0", "project" to build.project.name))
        }
        val matches = result.path("matches")
        assertEquals(build.id(), matches.first().path("id").asInt())
        assertTrue(matches.first().path("exact").asBoolean())
        assertEquals(1, matches.count { it.path("id").asInt() == build.id() }, "No duplicate")
    }

    @Test
    fun `Looking up a renamed project finds it by its new name only`() {
        val oldName = disjointName()
        val newName = disjointName()
        val project = asAdmin { project(NameDescription.nd(oldName, "")) }
        asAdmin {
            structureService.saveProject(
                Project(project.id, newName, project.description, project.isDisabled, project.signature)
            )
        }
        assertEquals(listOf(project.id()), lookupIds("PROJECT", newName.take(10)))
        assertEquals(emptyList(), lookupIds("PROJECT", oldName.take(10)))
    }

    @Test
    fun `Looking up a renamed branch finds it by its new name only`() {
        val oldName = disjointName()
        val newName = disjointName()
        val branch = asAdmin { project<Branch> { branch(oldName) } }
        asAdmin {
            structureService.saveBranch(
                Branch.of(branch.project, NameDescription.nd(newName, "")).withId(branch.id)
            )
        }
        assertEquals(listOf(branch.id()), lookupIds("BRANCH", newName.take(10)))
        assertEquals(emptyList(), lookupIds("BRANCH", oldName.take(10)))
    }

    @Test
    fun `Looking up a build whose display name changed finds it by its new display name only`() {
        val oldRelease = disjointName()
        val newRelease = disjointName()
        val build = asAdmin {
            project<Build> { branch<Build> { build("1").apply { release(oldRelease) } } }
        }
        asAdmin { build.release(newRelease) }
        assertEquals(listOf(build.id()), lookupIds("BUILD", newRelease.take(10)))
        assertEquals(emptyList(), lookupIds("BUILD", oldRelease.take(10)))
    }

    @Test
    fun `Looking up a promotion level by a partial name`() {
        asAdmin {
            project {
                branch {
                    val gold = promotionLevel("GOLD")
                    promotionLevel("SILVER")
                    val result = asReadOnlyUser {
                        lookupEntity.execute(
                            input("type" to "PROMOTION_LEVEL", "name" to "gol", "project" to project.name, "branch" to name)
                        )
                    }
                    val matches = result.path("matches")
                    assertEquals(1, matches.size())
                    assertEquals(gold.id(), matches.first().path("id").asInt())
                    assertEquals("GOLD", matches.first().path("name").asString())
                }
            }
        }
    }

    @Test
    fun `Looking up a validation stamp by its exact name`() {
        asAdmin {
            project {
                branch {
                    val vs = validationStamp("unit-tests")
                    validationStamp("unit-tests-slow")
                    val result = asReadOnlyUser {
                        lookupEntity.execute(
                            input("type" to "VALIDATION_STAMP", "name" to "unit-tests", "project" to project.name, "branch" to name)
                        )
                    }
                    val matches = result.path("matches")
                    assertEquals(2, matches.size())
                    assertEquals(vs.id(), matches.first().path("id").asInt(), "Exact match first")
                    assertTrue(matches.first().path("exact").asBoolean())
                }
            }
        }
    }

    @Test
    fun `Looking up a promotion level needs a project and a branch`() {
        val ex = assertThrows<AIToolException> {
            asReadOnlyUser { lookupEntity.execute(input("type" to "PROMOTION_LEVEL", "name" to "GOLD")) }
        }
        assertNotNull(ex.message)
        assertTrue(ex.message!!.contains("project") && ex.message!!.contains("branch"), ex.message)
    }
}
