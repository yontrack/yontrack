package net.nemerosa.ontrack.demo.seed

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The run data summarised in the hover card of a validation cell (#2279): the branch page of the UI
 * shows every run data type the seed can post, with its thresholds, and runs which pass, warn and
 * fail.
 */
class DemoRunDataSeedTest {

    private val clock = Clock.fixed(Instant.parse("2026-09-01T10:15:30Z"), ZoneOffset.UTC)

    private val dataset = DemoContent.dataset(emptyList())

    private fun seeded(): InMemoryDemoTarget =
        InMemoryDemoTarget().also { DemoSeed(it, clock, log = {}).run(dataset) }

    private val uiMain = dataset.projects
        .single { it.name == DemoContent.UI }
        .branches.single { it.name == DemoContent.MAIN }

    private fun dataTypeOf(stamp: String): String? =
        uiMain.validationStamps.single { it.name == stamp }.let { it.dataType?.id ?: it.chml?.let { CHML_DATA_TYPE_ID } }

    private val types = listOf("CHML", "ThresholdNumber", "ThresholdPercentage", "Fraction", "Metrics", "Text")
        .map { "net.nemerosa.ontrack.extension.general.validation.${it}ValidationDataType" }

    @Test
    fun `the runs of the UI carry data of every type the seed posts`() {
        val target = seeded()
        val runs = target.projects()
            .filterIsInstance<InMemoryDemoTarget.InMemoryProject>()
            .single { it.name == DemoContent.UI }
            .branches.single { it.name == DemoContent.MAIN }
            .builds.flatMap { it.validations }
            .filter { it.data != null }
        assertEquals(types.toSet(), runs.map { it.data!!.dataTypeId }.toSet())
    }

    @Test
    fun `the runs with data pass, warn and fail`() {
        val statuses = uiMain.builds.flatMap { it.validations }.filter { it.data != null }.map { it.status }.toSet()
        assertEquals(setOf(ValidationStatus.PASSED, ValidationStatus.WARNING, ValidationStatus.FAILED), statuses)
    }

    @Test
    fun `the status of a run with data is the one its thresholds give`() {
        uiMain.builds.forEach { build ->
            build.validations.filter { it.data != null }.forEach { validation ->
                val stamp = uiMain.validationStamps.single { it.name == validation.validationStamp }
                val expected = expectedStatus(stamp, validation.data!!)
                if (expected != null) {
                    assertEquals(
                        expected,
                        validation.status,
                        "${validation.validationStamp} of build ${build.name}",
                    )
                }
            }
        }
    }

    @Test
    fun `a run declaring data names a stamp which takes some`() {
        assertTrue(uiMain.builds.flatMap { it.validations }.filter { it.data != null }.all { dataTypeOf(it.validationStamp) != null })
        val broken = dataset.copy(
            projects = dataset.projects.map { project ->
                if (project.name != DemoContent.UI) project else project.copy(
                    branches = project.branches.map { branch ->
                        branch.copy(
                            builds = branch.builds.map { build ->
                                build.copy(
                                    validations = build.validations.map {
                                        if (it.validationStamp == DemoContent.BUILD) it.copy(data = mapOf("value" to 1)) else it
                                    },
                                )
                            },
                        )
                    },
                )
            },
        )
        val problem = assertFailsWith<IllegalArgumentException> { broken.validate() }
        assertTrue(problem.message!!.contains("declares data, but the stamp has no data type"), problem.message)
    }

    /**
     * The status the server computes: `ThresholdConfig.computeStatus` and
     * `CHMLValidationDataType.computeStatus`, `null` for a type without thresholds.
     */
    private fun expectedStatus(stamp: ValidationStampSpec, data: Map<String, Any?>): ValidationStatus? {
        stamp.chml?.let { chml ->
            val count = { level: CHML -> (data[level.name] as Number).toInt() }
            return when {
                chml.failedValue > 0 && count(chml.failedLevel) >= chml.failedValue -> ValidationStatus.FAILED
                chml.warningValue > 0 && count(chml.warningLevel) >= chml.warningValue -> ValidationStatus.WARNING
                else -> ValidationStatus.PASSED
            }
        }
        val config = stamp.dataType?.config ?: return null
        val value = when {
            data.containsKey("numerator") ->
                (data["numerator"] as Number).toInt() * 100 / (data["denominator"] as Number).toInt()
            else -> (data["value"] as? Number)?.toInt() ?: return null
        }
        val warning = (config["warningThreshold"] as Number?)?.toInt()
        val failure = (config["failureThreshold"] as Number?)?.toInt()
        val okIfGreater = config["okIfGreater"] as Boolean? ?: true
        val beyond = { threshold: Int? ->
            threshold != null && (if (okIfGreater) value < threshold else value > threshold)
        }
        return when {
            beyond(failure) -> ValidationStatus.FAILED
            beyond(warning) -> ValidationStatus.WARNING
            else -> ValidationStatus.PASSED
        }
    }
}
