package net.nemerosa.ontrack.graphql

import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.structure.ValidationRunStartService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.graphql.execution.ErrorType
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Reporting a validation as started by its pipeline (#2291).
 */
@AsAdminTest
class ValidationRunStartGraphQLIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var validationRunStartService: ValidationRunStartService

    @Test
    fun `Starting a validation of a build identified by its names`() {
        project {
            branch {
                val vs = validationStamp()
                build {
                    val data = run(
                        """
                            mutation {
                                startValidationRun(input: {
                                    project: "${project.name}",
                                    branch: "${branch.name}",
                                    build: "$name",
                                    validationStamp: "${vs.name}",
                                    url: "https://ci/run/1",
                                    dateTime: "2026-12-22T10:00:00"
                                }) {
                                    validationRunStart {
                                        buildId
                                        validationStamp { name }
                                        startedAt
                                        url
                                    }
                                    errors { message }
                                }
                            }
                        """
                    )
                    val start = assertNoUserError(data, "startValidationRun").path("validationRunStart")
                    assertEquals(id(), start.path("buildId").asInt())
                    assertEquals(vs.name, start.path("validationStamp").path("name").asString())
                    assertEquals("https://ci/run/1", start.path("url").asString())
                    val stored = validationRunStartService.getValidationRunStarts(this).single()
                    assertEquals(vs.id(), stored.validationStampId)
                    assertEquals(LocalDateTime.of(2026, 12, 22, 10, 0), stored.signature.time)
                }
            }
        }
    }

    @Test
    fun `The latest start of a validation replaces the previous one`() {
        project {
            branch {
                val vs = validationStamp()
                build {
                    fun start(time: String, url: String?) = assertNoUserError(
                        run(
                            """
                                mutation {
                                    startValidationRunById(input: {
                                        buildId: $id,
                                        validationStamp: "${vs.name}",
                                        ${url?.let { "url: \"$it\"," } ?: ""}
                                        dateTime: "$time"
                                    }) {
                                        errors { message }
                                    }
                                }
                            """
                        ),
                        "startValidationRunById",
                    )
                    start("2026-12-22T10:00:00", "https://ci/run/1")
                    start("2026-12-22T11:00:00", null)
                    val stored = validationRunStartService.getValidationRunStarts(this).single()
                    assertEquals(LocalDateTime.of(2026, 12, 22, 11, 0), stored.signature.time)
                    assertEquals(null, stored.url)
                }
            }
        }
    }

    @Test
    fun `Starts of the validations of a build`() {
        project {
            branch {
                val vs1 = validationStamp()
                val vs2 = validationStamp()
                build {
                    validationRunStartService.startValidationRun(this, vs1.name, url = "https://ci/run/1")
                    validationRunStartService.startValidationRun(this, vs2.name)
                    val data = run(
                        """
                            {
                                build(id: $id) {
                                    validationStarts {
                                        validationStamp { name }
                                        url
                                        startedAt
                                        creation { user }
                                    }
                                }
                            }
                        """
                    )
                    val starts = data.path("build").path("validationStarts")
                        .associateBy { it.path("validationStamp").path("name").asString() }
                    assertEquals(setOf(vs1.name, vs2.name), starts.keys)
                    assertEquals("https://ci/run/1", starts.getValue(vs1.name).path("url").asString())
                    assertTrue(starts.getValue(vs2.name).path("url").isNull)
                    assertTrue(starts.getValue(vs1.name).path("startedAt").asString().isNotBlank())
                    assertTrue(starts.getValue(vs1.name).path("creation").path("user").asString().isNotBlank())
                }
            }
        }
    }

    @Test
    fun `Starting a validation on a stamp which does not exist fails as for a validation run`() {
        project {
            branch {
                build {
                    val data = run(
                        """
                            mutation {
                                startValidationRunById(input: {
                                    buildId: $id,
                                    validationStamp: "UNKNOWN"
                                }) {
                                    errors { message }
                                }
                            }
                        """
                    )
                    val errors = data.path("startValidationRunById").path("errors")
                    assertEquals(1, errors.size())
                    assertTrue(validationRunStartService.getValidationRunStarts(this).isEmpty())
                }
            }
        }
    }

    @Test
    fun `The link to the pipeline run must be a short enough HTTP URL`() {
        project {
            branch {
                val vs = validationStamp()
                build {
                    listOf("javascript:alert(1)", "https://ci/" + "x".repeat(500)).forEach { url ->
                        val data = run(
                            """
                                mutation {
                                    startValidationRunById(input: {
                                        buildId: $id,
                                        validationStamp: "${vs.name}",
                                        url: "$url"
                                    }) {
                                        errors { message }
                                    }
                                }
                            """
                        )
                        assertEquals(1, data.path("startValidationRunById").path("errors").size(), url)
                    }
                    assertTrue(validationRunStartService.getValidationRunStarts(this).isEmpty())
                }
            }
        }
    }

    @Test
    fun `Starting a validation needs the authorization to create a validation run`() {
        project {
            branch {
                val vs = validationStamp()
                build {
                    withGrantViewAndNOParticipationToAll {
                        asAccountWithProjectRole(Roles.PROJECT_READ_ONLY) {
                            runWithError(
                                """
                                    mutation {
                                        startValidationRunById(input: {
                                            buildId: $id,
                                            validationStamp: "${vs.name}"
                                        }) {
                                            errors { message }
                                        }
                                    }
                                """,
                                errorClassification = ErrorType.FORBIDDEN,
                            )
                        }
                    }
                    assertTrue(validationRunStartService.getValidationRunStarts(this).isEmpty())
                }
            }
        }
    }

    @Test
    fun `A start goes with its build`() {
        project {
            branch {
                val vs = validationStamp()
                val build = build()
                validationRunStartService.startValidationRun(build, vs.name)
                structureService.deleteBuild(build.id)
                assertTrue(
                    validationRunStartService.getBranchValidationRunStarts(this, 0).isEmpty()
                )
            }
        }
    }
}
