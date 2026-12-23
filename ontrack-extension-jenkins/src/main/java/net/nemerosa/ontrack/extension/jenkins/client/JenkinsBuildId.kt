package net.nemerosa.ontrack.extension.jenkins.client

/**
 * Build a queue item became.
 *
 * @property number Build number
 * @property url Absolute URL of the build, as Jenkins reports it
 */
data class JenkinsBuildId(
    val number: Int,
    val url: String? = null,
) {
    fun url(path: String) = "$path/$number"
}
