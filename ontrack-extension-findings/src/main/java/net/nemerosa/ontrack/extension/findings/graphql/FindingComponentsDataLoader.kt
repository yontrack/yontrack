package net.nemerosa.ontrack.extension.findings.graphql

import net.nemerosa.ontrack.extension.findings.model.Finding
import net.nemerosa.ontrack.extension.findings.query.FindingQueryService
import org.springframework.graphql.execution.BatchLoaderRegistry
import org.springframework.stereotype.Component
import reactor.core.publisher.Mono

/**
 * The batching behind `Finding.components`: the components of the findings of a page are loaded
 * in one query per project ([FindingQueryService.getFindingsComponents]) rather than per finding.
 *
 * Every finding gets an answer, the field being a list which is never null: an empty one for a
 * finding the user cannot see, or never observed by a tagged scan.
 */
@Component
class FindingComponentsDataLoader(
    registry: BatchLoaderRegistry,
    private val findingQueryService: FindingQueryService,
) {

    init {
        registry.forName<Finding, List<String>>(NAME)
            // On the thread of the GraphQL execution, which carries the security context of the caller
            .registerMappedBatchLoader { keys, _ -> Mono.fromCallable { load(keys) } }
    }

    private fun load(keys: Set<Finding>): Map<Finding, List<String>> {
        val components = findingQueryService.getFindingsComponents(keys)
        return keys.associateWith { finding -> components[finding.id] ?: emptyList() }
    }

    companion object {
        /**
         * The name the data fetcher of the field asks for the loader under
         */
        const val NAME = "findingComponents"
    }
}
