package net.nemerosa.ontrack.extension.findings.export

import net.nemerosa.ontrack.extension.findings.export.FindingsExportFixtures.buildExport
import net.nemerosa.ontrack.extension.findings.export.FindingsExportFixtures.finding
import net.nemerosa.ontrack.extension.findings.export.FindingsExportFixtures.projectExport
import net.nemerosa.ontrack.extension.findings.export.FindingsExportFixtures.row
import net.nemerosa.ontrack.extension.findings.export.FindingsExportFixtures.writeToString
import net.nemerosa.ontrack.extension.findings.model.FindingAcceptance
import net.nemerosa.ontrack.extension.findings.model.FindingSeverity
import net.nemerosa.ontrack.extension.findings.model.FindingState
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FindingsHtmlWriterTest {

    private val writer = FindingsHtmlWriter()

    private fun html(export: FindingsExport): String = writer.writeToString(export)

    private fun doc(export: FindingsExport): Document = Jsoup.parse(html(export))

    private fun Document.headers(): List<String> = select("table.findings thead th").map { it.text() }

    @Test
    fun `A self-contained document, with a strict content security policy`() {
        val text = html(projectExport(row()))
        assertTrue(text.startsWith("<!DOCTYPE html>"))
        val doc = Jsoup.parse(text)
        assertEquals(
            "default-src 'none'; style-src 'unsafe-inline'",
            doc.selectFirst("meta[http-equiv=Content-Security-Policy]")?.attr("content"),
        )
        assertTrue(doc.select("script").isEmpty())
        assertTrue(doc.select("link, img, iframe, object").isEmpty())
        assertNotNull(doc.selectFirst("head > style"))
        assertTrue(doc.selectFirst("head > style")!!.data().contains("@page"))
    }

    @Test
    fun `Title, scope and generation`() {
        val doc = doc(projectExport(row()))
        assertEquals("Security findings — project payments", doc.title())
        assertEquals("Security findings — project payments", doc.selectFirst("h1")?.text())
        val meta = doc.selectFirst(".meta")!!.text()
        assertTrue(meta.contains("2026-12-26T10:30:00Z"), meta)
        assertTrue(meta.contains("Alice Admin"), meta)
        assertTrue(meta.contains("Yontrack 6.1.0"), meta)
        assertEquals(
            "https://yontrack.example.com/extension/findings/project/10",
            doc.selectFirst(".meta a")?.attr("href"),
        )
    }

    @Test
    fun `Build title`() {
        assertEquals("Security findings — build 1.2.0 of branch main", doc(buildExport(row(new = true))).title())
    }

    @Test
    fun `The filters, verbatim, or none`() {
        assertEquals("Filters: none", doc(projectExport(row())).selectFirst(".filters")?.text())
        assertEquals(
            "Filters: Severity: High · Branch: main",
            doc(
                projectExport(
                    row(),
                    filters = listOf(FindingsExportCriterion("Severity", "High"), FindingsExportCriterion("Branch", "main")),
                )
            ).selectFirst(".filters")?.text(),
        )
    }

    @Test
    fun `The counts by severity and state`() {
        val doc = doc(
            projectExport(
                row(finding(id = 1, severity = FindingSeverity.CRITICAL)),
                row(finding(id = 2, severity = FindingSeverity.CRITICAL), state = FindingState.RESOLVED),
                row(finding(id = 3, severity = FindingSeverity.LOW)),
            )
        )
        val counts = doc.selectFirst("table.counts")!!
        assertEquals(listOf("Severity", "Open", "Accepted", "Resolved", "Total"), counts.select("thead th").map { it.text() })
        assertEquals(
            listOf(
                listOf("Critical", "1", "0", "1", "2"),
                listOf("Low", "1", "0", "0", "1"),
                listOf("Total", "2", "0", "1", "3"),
            ),
            counts.select("tbody tr").map { tr -> tr.select("th, td").map { it.text() } },
        )
    }

    @Test
    fun `Build summary, new count and stamps, and a column for the findings without exposure on the branch`() {
        val doc = doc(buildExport(row(new = true, stateOnBranch = null)))
        val summary = doc.selectFirst(".summary")!!.text()
        assertTrue(summary.contains("1 new"), summary)
        assertTrue(summary.contains("Scanned by image-scan, dependencies-scan"), summary)
        assertEquals(
            listOf("Severity", "Open", "Accepted", "Resolved", "Not exposed", "Total"),
            doc.select("table.counts thead th").map { it.text() },
        )
    }

    @Test
    fun `No truncation notice when every finding is there`() {
        assertNull(doc(projectExport(row())).selectFirst(".truncated"))
    }

    @Test
    fun `A truncation notice when the cap was hit`() {
        val notice = doc(projectExport(row(), total = 7000)).selectFirst(".truncated")?.text()
        assertEquals("Truncated: 1 of the 7000 matching findings are listed, the maximum of an export being 5000. Narrow the filter to get them all.", notice)
    }

    @Test
    fun `Project table, with the columns of the page`() {
        val doc = doc(projectExport(row(exposedOn = listOf("main", "release/1.0"))))
        assertEquals(
            listOf("Severity", "Finding", "Location", "Components", "Scanner", "Kind", "State", "Exposed on", "Exposed for", "Last seen"),
            doc.headers(),
        )
        val cells = doc.select("table.findings tbody tr").single().select("td").map { it.text() }
        assertEquals(
            listOf(
                "High",
                "CVE-2026-0001 Remote code execution in lib",
                "pkg:maven/org.example/lib",
                "—",
                "trivy",
                "Dependencies",
                "Open",
                "main, release/1.0",
                "3 days",
                "2026-12-25T10:30:00Z",
            ),
            cells,
        )
        val link = doc.selectFirst("table.findings tbody a")!!
        assertEquals("https://yontrack.example.com/extension/findings/finding/1", link.attr("href"))
        assertEquals("noopener noreferrer", link.attr("rel"))
    }

    @Test
    fun `Build table, with the columns of the page`() {
        val doc = doc(
            buildExport(
                row(
                    new = true,
                    stamps = listOf("image-scan", "dependencies-scan"),
                    stateOnBranch = FindingState.ACCEPTED,
                    acceptance = FindingAcceptance("Not reachable", LocalDate.of(2027, 3, 31), "suppressions.yaml"),
                    components = listOf("backend", "frontend"),
                )
            )
        )
        assertEquals(
            listOf("Severity", "Finding", "Location", "Components", "Installed / fixed", "Stamps", "Acceptance", "State on main"),
            doc.headers(),
        )
        assertEquals(
            listOf(
                "High",
                "CVE-2026-0001 New Remote code execution in lib",
                "pkg:maven/org.example/lib",
                "backend, frontend",
                "1.0.0 → 1.0.1",
                "image-scan, dependencies-scan",
                "Accepted until 2027-03-31: Not reachable (suppressions.yaml)",
                "Accepted",
            ),
            doc.select("table.findings tbody tr").single().select("td").map { it.text() },
        )
    }

    @Test
    fun `The severity is always spelled out`() {
        val cell = doc(projectExport(row(finding(severity = FindingSeverity.CRITICAL)))).selectFirst("table.findings tbody td")!!
        assertEquals("Critical", cell.text())
        assertTrue(cell.selectFirst(".severity-CRITICAL") != null)
    }

    @Test
    fun `Scanner data is inert`() {
        val text = html(
            projectExport(
                row(
                    finding(
                        title = "<script>alert(1)</script>",
                        location = "\"><img src=x onerror=alert(1)>",
                        url = "javascript:alert(1)",
                    )
                )
            )
        )
        assertFalse(text.contains("<script>"))
        assertFalse(text.contains("<img"))
        val doc = Jsoup.parse(text)
        assertTrue(doc.select("script, img").isEmpty())
        assertTrue(doc.select("a[href^=javascript]").isEmpty())
        assertTrue(doc.text().contains("<script>alert(1)</script>"))
    }

    @Test
    fun `The scope in the page footer is escaped for CSS`() {
        val style = doc(
            FindingsExportFixtures.buildExport(row(new = true)).copy(
                scope = FindingsExportScope.OfBuild("payments", "main", "1.0\"}</style><script>")
            )
        ).selectFirst("head > style")!!.data()
        assertFalse(style.contains("</style>"))
        assertFalse(style.contains("\"}"))
    }

    @Test
    fun `The scope in the page footer keeps its spaces and its characters beyond the BMP`() {
        val style = doc(
            buildExport(row(new = true)).copy(
                scope = FindingsExportScope.OfBuild("payments", "main", "1.0 (rc) \uD83D\uDE80")
            )
        ).selectFirst("head > style")!!.data()
        // Every escape is followed by its own space, then comes the real one
        assertTrue(style.contains("rc\\000029  \\01f680  of branch main"), style)
    }

    @Test
    fun `The counts say on which branch their states are`() {
        assertEquals("States on the branch main.", doc(buildExport(row(new = true))).selectFirst(".states")?.text())
        assertNull(doc(projectExport(row())).selectFirst(".states"))
    }
}
