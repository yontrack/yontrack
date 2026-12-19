package net.nemerosa.ontrack.graphql.dashboards

import graphql.schema.idl.SchemaParser
import graphql.schema.idl.UnExecutableSchemaGenerator
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblem
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblemCode
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariable
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariableTargets
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariableType
import net.nemerosa.ontrack.model.support.OntrackConfigProperties
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WidgetDefinitionQueryValidationTest {

    private val schema = UnExecutableSchemaGenerator.makeUnExecutableSchema(
        SchemaParser().parse(
            """
                type Query {
                    projects(name: String, favourites: Boolean, limit: Int, ratio: Float, status: Status, ids: [Int!]): [Project!]!
                    branches(project: String!, name: String!): [Branch!]!
                }
                type Project {
                    name: String!
                    parent: Project
                    branches(name: String): [Branch!]!
                }
                type Branch {
                    name: String!
                    project: Project!
                }
                enum Status { OPEN CLOSED }
                type Mutation {
                    createProject(name: String!): Project
                }
                type Subscription {
                    project: Project
                }
            """
        )
    )

    private fun limits(code: OntrackConfigProperties.GraphQLLimitsProperties.() -> Unit = {}) =
        OntrackConfigProperties.GraphQLLimitsProperties().apply(code)

    private fun problems(
        query: String,
        variables: List<WidgetDefinitionVariable> = emptyList(),
        limits: OntrackConfigProperties.GraphQLLimitsProperties = limits(),
    ): List<WidgetDefinitionProblem> =
        WidgetDefinitionQueryValidation(schema, limits)
            // P stands for the dollar of a variable, which Kotlin would read as a template
            .validate(query.replace("P_", "\$").trimIndent(), variables)

    private fun variable(
        name: String,
        type: WidgetDefinitionVariableType,
        required: Boolean = false,
        choices: List<String>? = null,
        targets: WidgetDefinitionVariableTargets? = null,
    ) = WidgetDefinitionVariable(
        name = name,
        label = name,
        type = type,
        required = required,
        choices = choices,
        targets = targets,
    )

    private fun List<WidgetDefinitionProblem>.assertCodes(vararg codes: WidgetDefinitionProblemCode) {
        assertEquals(codes.toList(), map { it.code }, "Problems: $this")
        assertTrue(all { it.location == "/query" }, "All in the query: $this")
    }

    private fun List<WidgetDefinitionProblem>.assertNone() {
        assertEquals(emptyList(), this)
    }

    @Test
    fun `A query valid against the schema has no problem`() {
        problems("{ projects { name branches { name } } }").assertNone()
        problems("query Projects { projects { name } }").assertNone()
    }

    @Test
    fun `A definition needs a query`() {
        problems("   ").assertCodes(WidgetDefinitionProblemCode.QUERY_REQUIRED)
    }

    @Test
    fun `A query which does not parse is a problem, with where it stops`() {
        val problems = problems(
            """
                {
                    projects { name
            """
        )
        problems.assertCodes(WidgetDefinitionProblemCode.QUERY_SYNTAX)
        assertNotNull(problems.single().line)
        assertNotNull(problems.single().column)
    }

    @Test
    fun `A mutation is refused`() {
        problems("""mutation { createProject(name: "test") { name } }""")
            .assertCodes(WidgetDefinitionProblemCode.QUERY_NOT_A_QUERY)
    }

    @Test
    fun `A subscription is refused`() {
        problems("subscription { project { name } }")
            .assertCodes(WidgetDefinitionProblemCode.QUERY_NOT_A_QUERY)
    }

    @Test
    fun `Two operations are refused`() {
        problems(
            """
                query A { projects { name } }
                query B { projects { name } }
            """
        ).assertCodes(WidgetDefinitionProblemCode.QUERY_OPERATION_COUNT)
    }

    @Test
    fun `A document without any operation is refused`() {
        val problems = problems("fragment P on Project { name }")
        assertTrue(
            problems.any { it.code == WidgetDefinitionProblemCode.QUERY_OPERATION_COUNT },
            "Problems: $problems"
        )
    }

    @Test
    fun `A query hiding a mutation behind a query is refused twice`() {
        val problems = problems(
            """
                query A { projects { name } }
                mutation B { createProject(name: "test") { name } }
            """
        )
        assertEquals(
            setOf(WidgetDefinitionProblemCode.QUERY_OPERATION_COUNT, WidgetDefinitionProblemCode.QUERY_NOT_A_QUERY),
            problems.map { it.code }.toSet()
        )
    }

    @Test
    fun `An unknown field is a problem, with its position`() {
        val problems = problems(
            """
                {
                    projects {
                        nope
                    }
                }
            """
        )
        problems.assertCodes(WidgetDefinitionProblemCode.QUERY_INVALID)
        assertEquals(3, problems.single().line)
        assertTrue("nope" in problems.single().message, problems.single().message)
    }

    @Test
    fun `Every error against the schema is reported`() {
        val problems = problems("{ projects { nope } branches(project: \"p\") { name } }")
        problems.assertCodes(WidgetDefinitionProblemCode.QUERY_INVALID, WidgetDefinitionProblemCode.QUERY_INVALID)
        assertEquals(
            listOf("Field 'nope' in type 'Project' is undefined", "Missing field argument 'name'"),
            problems.map { it.message }
        )
    }

    @Test
    fun `A query deeper than the limit is refused`() {
        val query = "{ projects { parent { parent { name } } } }"
        problems(query, limits = limits { maxDepth = 4 }).assertNone()
        val problems = problems(query, limits = limits { maxDepth = 3 })
        problems.assertCodes(WidgetDefinitionProblemCode.QUERY_LIMIT)
        assertEquals(
            "The query has a depth of 4, more than the 3 allowed (ontrack.config.graphql.limits.max-depth).",
            problems.single().message
        )
    }

    @Test
    fun `A query more complex than the limit is refused`() {
        val query = "{ projects { name branches { name } } }"
        problems(query, limits = limits { maxComplexity = 4 }).assertNone()
        problems(query, limits = limits { maxComplexity = 3 })
            .assertCodes(WidgetDefinitionProblemCode.QUERY_LIMIT)
    }

    @Test
    fun `The limits apply whatever their mode, a definition being kept`() {
        problems(
            "{ projects { parent { name } } }",
            limits = limits {
                maxDepth = 2
                mode = OntrackConfigProperties.GraphQLLimitsMode.WARN
            }
        ).assertCodes(WidgetDefinitionProblemCode.QUERY_LIMIT)
    }

    @Test
    fun `A query with more aliases or directives than the limit is refused`() {
        problems("{ a: projects { n: name } }", limits = limits { maxAliases = 1 })
            .assertCodes(WidgetDefinitionProblemCode.QUERY_LIMIT)
        problems(
            "{ projects { name @include(if: true) @skip(if: false) } }",
            limits = limits { maxDirectivesPerLocation = 1 }
        ).assertCodes(WidgetDefinitionProblemCode.QUERY_LIMIT)
    }

    @Test
    fun `The depth of a query with variables is measured without their values`() {
        val variables = listOf(
            variable(
                "branch", WidgetDefinitionVariableType.BRANCH, required = true,
                targets = WidgetDefinitionVariableTargets(project = "p", branch = "b"),
            ),
            variable("details", WidgetDefinitionVariableType.BOOLEAN, required = true),
            variable("hidden", WidgetDefinitionVariableType.BOOLEAN, required = true),
        )
        val query = """
            query (P_p: String!, P_b: String!, P_details: Boolean!, P_hidden: Boolean!) {
                branches(project: P_p, name: P_b) {
                    name
                    project @include(if: P_details) { parent { name } }
                    other: project @skip(if: P_hidden) { parent { name } }
                }
            }
        """
        problems(query, variables, limits { maxDepth = 4 }).assertNone()
        // Whatever the value of a boolean, the fields it may bring are counted
        problems(query, variables, limits { maxDepth = 3 })
            .assertCodes(WidgetDefinitionProblemCode.QUERY_LIMIT)
        problems(query, variables, limits { maxComplexity = 8 }).assertNone()
        problems(query, variables, limits { maxComplexity = 4 })
            .assertCodes(WidgetDefinitionProblemCode.QUERY_LIMIT)
    }

    @Test
    fun `A variable of the query which the definition does not declare is a problem`() {
        val problems = problems(
            "query (P_name: String, P_limit: Int) { projects(name: P_name, limit: P_limit) { name } }",
            listOf(variable("name", WidgetDefinitionVariableType.STRING)),
        )
        problems.assertCodes(WidgetDefinitionProblemCode.QUERY_VARIABLE_UNDECLARED)
        assertTrue("\$limit" in problems.single().message, problems.single().message)
        assertEquals(1, problems.single().line)
    }

    @Test
    fun `A variable of the definition which the query does not use is no problem`() {
        problems(
            "{ projects { name } }",
            listOf(variable("name", WidgetDefinitionVariableType.STRING)),
        ).assertNone()
    }

    @Test
    fun `Each type of variable feeds the GraphQL types it fits`() {
        problems(
            """
                query (P_name: String, P_fav: Boolean, P_limit: Int, P_ratio: Float, P_status: Status, P_text: String) {
                    projects(name: P_name, favourites: P_fav, limit: P_limit, ratio: P_ratio, status: P_status) { name }
                    other: projects(name: P_text) { name }
                }
            """,
            listOf(
                variable("name", WidgetDefinitionVariableType.STRING),
                variable("fav", WidgetDefinitionVariableType.BOOLEAN),
                variable("limit", WidgetDefinitionVariableType.NUMBER),
                variable("ratio", WidgetDefinitionVariableType.NUMBER),
                variable("status", WidgetDefinitionVariableType.CHOICE, choices = listOf("OPEN", "CLOSED")),
                variable("text", WidgetDefinitionVariableType.CHOICE, choices = listOf("a", "b")),
            ),
        ).assertNone()
    }

    @Test
    fun `A variable of the query whose type does not fit the one of the definition is a problem`() {
        val problems = problems(
            """
                query (P_name: String, P_fav: Boolean, P_limit: Int, P_status: Status, P_ids: [Int!]) {
                    projects(name: P_name, favourites: P_fav, limit: P_limit, status: P_status, ids: P_ids) { name }
                }
            """,
            listOf(
                variable("name", WidgetDefinitionVariableType.NUMBER),
                variable("fav", WidgetDefinitionVariableType.STRING),
                variable("limit", WidgetDefinitionVariableType.BOOLEAN),
                // DONE is no value of the enumeration
                variable("status", WidgetDefinitionVariableType.CHOICE, choices = listOf("OPEN", "DONE")),
                variable("ids", WidgetDefinitionVariableType.NUMBER),
            ),
        )
        problems.assertCodes(
            WidgetDefinitionProblemCode.QUERY_VARIABLE_TYPE,
            WidgetDefinitionProblemCode.QUERY_VARIABLE_TYPE,
            WidgetDefinitionProblemCode.QUERY_VARIABLE_TYPE,
            WidgetDefinitionProblemCode.QUERY_VARIABLE_TYPE,
            WidgetDefinitionProblemCode.QUERY_VARIABLE_TYPE,
        )
    }

    @Test
    fun `The parts of an entity feed the text variables its targets name`() {
        val query = "query (P_p: String!, P_b: String!) { branches(project: P_p, name: P_b) { name } }"
        problems(
            query,
            listOf(
                variable(
                    "branch", WidgetDefinitionVariableType.BRANCH, required = true,
                    targets = WidgetDefinitionVariableTargets(project = "p", branch = "b"),
                )
            ),
        ).assertNone()
        // The name of an entity variable is no variable of the query, and a project has no branch
        problems(
            "query (P_project: String!, P_b: String!) { branches(project: P_project, name: P_b) { name } }",
            listOf(
                variable(
                    "project", WidgetDefinitionVariableType.PROJECT, required = true,
                    targets = WidgetDefinitionVariableTargets(project = "p", branch = "b"),
                )
            ),
        ).assertCodes(
            WidgetDefinitionProblemCode.QUERY_VARIABLE_UNDECLARED,
            WidgetDefinitionProblemCode.QUERY_VARIABLE_UNDECLARED,
        )
    }

    @Test
    fun `A required variable of the query needs a value from the definition`() {
        val query = "query (P_p: String!, P_b: String! = \"main\") { branches(project: P_p, name: P_b) { name } }"
        problems(
            query,
            listOf(
                variable("p", WidgetDefinitionVariableType.STRING),
                variable("b", WidgetDefinitionVariableType.STRING),
            ),
        ).assertCodes(WidgetDefinitionProblemCode.QUERY_VARIABLE_TYPE)
        problems(
            query,
            listOf(
                variable("p", WidgetDefinitionVariableType.STRING, required = true),
                variable("b", WidgetDefinitionVariableType.STRING),
            ),
        ).assertNone()
        problems(
            query,
            listOf(
                variable("p", WidgetDefinitionVariableType.STRING).copy(default = "yontrack".asJson()),
                variable("b", WidgetDefinitionVariableType.STRING),
            ),
        ).assertNone()
    }

    @Test
    fun `Two variables of the definition cannot feed the same variable of the query`() {
        val problems = problems(
            "query (P_p: String) { projects(name: P_p) { name } }",
            listOf(
                variable("p", WidgetDefinitionVariableType.STRING),
                variable(
                    "project", WidgetDefinitionVariableType.PROJECT,
                    targets = WidgetDefinitionVariableTargets(project = "p"),
                ),
            ),
        )
        assertEquals(
            listOf(WidgetDefinitionProblemCode.VARIABLE_INVALID to "/variables/1"),
            problems.map { it.code to it.location }
        )
    }

    @Test
    fun `The problems of the variables are reported even when the query does not parse`() {
        val problems = problems(
            "{ projects {",
            listOf(
                variable("p", WidgetDefinitionVariableType.STRING),
                variable("p", WidgetDefinitionVariableType.NUMBER),
            ),
        )
        assertEquals(
            listOf(
                WidgetDefinitionProblemCode.QUERY_SYNTAX to "/query",
                WidgetDefinitionProblemCode.VARIABLE_INVALID to "/variables/1",
            ),
            problems.map { it.code to it.location }
        )
    }

    @Test
    fun `All the problems of a query are reported together`() {
        val problems = problems(
            "mutation (P_name: String!, P_other: Int) { createProject(name: P_name) { nope } }",
            listOf(variable("name", WidgetDefinitionVariableType.BOOLEAN, required = true)),
        )
        assertEquals(
            setOf(
                WidgetDefinitionProblemCode.QUERY_NOT_A_QUERY,
                WidgetDefinitionProblemCode.QUERY_INVALID,
                WidgetDefinitionProblemCode.QUERY_VARIABLE_TYPE,
                WidgetDefinitionProblemCode.QUERY_VARIABLE_UNDECLARED,
            ),
            problems.map { it.code }.toSet(),
            "Problems: $problems"
        )
    }

}
