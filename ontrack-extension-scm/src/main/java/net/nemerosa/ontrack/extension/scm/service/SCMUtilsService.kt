package net.nemerosa.ontrack.extension.scm.service

import java.util.function.Predicate

/**
 * Generic service around the SCM
 */
interface SCMUtilsService {

    fun getPathFilter(patterns: List<String>?): Predicate<String>

}
