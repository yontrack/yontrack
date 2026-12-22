package net.nemerosa.ontrack.model.support

import net.nemerosa.ontrack.model.support.tree.DefaultNodeFactory
import net.nemerosa.ontrack.model.support.tree.Node
import net.nemerosa.ontrack.model.support.tree.NodeFactory
import net.nemerosa.ontrack.model.support.tree.NodeVisitor
import net.nemerosa.ontrack.model.support.tree.support.Markup
import org.apache.commons.text.StringEscapeUtils.escapeHtml4

object MessageAnnotationUtils {

    fun annotate(text: String?, messageAnnotators: List<MessageAnnotator?>?): String {
        if (text.isNullOrBlank()) return ""
        val root = annotateAsNode(text, messageAnnotators)
        val html = StringBuilder()
        root.visit(object : NodeVisitor<Markup> {
            override fun start(node: Node<Markup>) {
                val m = node.data
                if (m != null) {
                    if (m.isOnlyText) {
                        html.append(escapeHtml4(m.text))
                    } else {
                        html.append("<").append(m.type)
                        m.attributes.orEmpty().forEach { (key, value) ->
                            html.append(" ").append(escapeHtml4(key)).append("=\"").append(escapeHtml4(value)).append("\"")
                        }
                        if (node.isLeaf) {
                            html.append("/>")
                        } else {
                            html.append(">")
                        }
                    }
                }
            }

            override fun end(node: Node<Markup>) {
                val m = node.data
                if (m != null && !m.isOnlyText && !node.isLeaf) {
                    html.append("</").append(m.type).append(">")
                }
            }
        })
        return html.toString()
    }

    fun annotateAsNode(text: String?, messageAnnotators: List<MessageAnnotator?>?): Node<Markup> {
        val factory: NodeFactory<Markup> = DefaultNodeFactory()
        var root = factory.leaf(Markup.text(text))
        if (messageAnnotators != null) {
            for (messageAnnotator in messageAnnotators) {
                if (messageAnnotator != null) {
                    root = root.transform({ node ->
                        if (node.isLeaf) {
                            val nodeData = node.data
                            if (nodeData != null) {
                                val text1 = nodeData.text
                                if (!text1.isNullOrBlank()) {
                                    val annotations = messageAnnotator.annotate(text1)
                                    val nodes = mutableListOf<Node<Markup>>()
                                    for (annotation in annotations) {
                                        if (annotation.isText()) {
                                            nodes.add(factory.leaf(Markup.text(annotation.text)))
                                        } else {
                                            val child = factory.leaf(Markup.of(annotation.type, annotation.attributes))
                                            if (annotation.hasText()) {
                                                child.append(
                                                    factory.leaf(Markup.text(annotation.text))
                                                )
                                            }
                                            nodes.add(child)
                                        }
                                    }
                                    return@transform factory.node(null, nodes)
                                }
                            }
                        }
                        node
                    }, factory)
                }
            }
        }
        return root
    }

}
