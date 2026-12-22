package net.nemerosa.ontrack.model.support.tree

import net.nemerosa.ontrack.model.support.tree.support.Markup
import net.nemerosa.ontrack.model.support.tree.support.Markup.Companion.of
import net.nemerosa.ontrack.test.TestUtils
import org.junit.jupiter.api.Test

class NodeTest {

    @Test
    fun json() {
        val factory: NodeFactory<Markup> = DefaultNodeFactory()
        val root = factory.node(
            null,
            listOf(
                factory.node(
                    of("link").attr("url", "http://test/id/177"),
                    listOf(
                        factory.leaf(Markup.text("#")),
                        factory.node(
                            of("em"),
                            listOf(
                                factory.leaf(Markup.text("177"))
                            )
                        )
                    )
                ),
                factory.leaf(Markup.text(" One match"))
            )
        )
        TestUtils.assertJsonWrite(
            TestUtils.resourceJson("/node.json"),
            root
        )
    }

}
