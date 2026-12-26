package net.nemerosa.ontrack.extension.findings.export

import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.common.api.APIName
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component

/**
 * Configuration of the security findings.
 */
@Component
@ConfigurationProperties(prefix = "ontrack.config.extension.findings")
@APIName("Findings configuration")
@APIDescription("Configuration of the security findings: their export.")
class FindingsConfigProperties {

    @APIDescription("Export of the findings of a project or of a build")
    var export = ExportConfigProperties()

    /**
     * Export of the findings.
     */
    class ExportConfigProperties {
        @APIDescription(
            "Maximum number of findings in an export, whatever its format. The default one is the number of " +
                    "results per run GitHub code scanning keeps of a SARIF file."
        )
        var maxRows: Int = 5_000
    }
}
