package net.nemerosa.ontrack.git.support

import net.nemerosa.ontrack.common.Utils
import java.io.File

/**
 * Utility classes that use the Git command line when the JGit client is not enough.
 */
object GitClientSupport {

    /**
     * Returns the list of tags a commit belongs to.
     *
     *
     * Same as:
     * <pre>
     * git tag --contains $commitId
    </pre> *
     *
     *
     * **Note**: the returned list of tags is *not* ordered.
     *
     * @param wd       Repository directory
     * @param commitId Commit to search, as a full or abbreviated object ID
     * @return List of tag names
     */
    fun tagContains(wd: File, commitId: String): List<String> {
        // Only an object ID reaches the command line, never an option (#2298)
        require(OBJECT_ID.matches(commitId)) { "Not a commit ID: $commitId" }
        return Utils.asList(Utils.run(wd, "git", "tag", "--contains", commitId))
    }

    private val OBJECT_ID = Regex("[0-9a-fA-F]{4,64}")

}
