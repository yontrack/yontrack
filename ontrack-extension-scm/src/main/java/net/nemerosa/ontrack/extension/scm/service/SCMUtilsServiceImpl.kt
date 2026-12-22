package net.nemerosa.ontrack.extension.scm.service

import org.springframework.stereotype.Service
import java.util.function.Predicate
import java.util.regex.Pattern

@Service
class SCMUtilsServiceImpl : SCMUtilsService {

    override fun getPathFilter(patterns: List<String>?): Predicate<String> =
        if (patterns.isNullOrEmpty()) {
            Predicate { true }
        } else {
            Predicate { path ->
                patterns.asSequence()
                    .map { pattern ->
                        Pattern.compile(
                            "^" +
                                    pattern
                                        .replace("**", "\$MULTI\$")
                                        .replace("*", "\$SINGLE\$")
                                        .replace("\$SINGLE\$", "[^\\/]+")
                                        .replace("\$MULTI\$", ".*") +
                                    "$"
                        )
                    }
                    .any { pattern -> pattern.matcher(path).matches() }
            }
        }

}
