package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.stereotype.Component
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Records the conversations sent to the provider of the tests, whichever it is, for the tests to
 * check what the engine sends to the model.
 */
@Component
class TestRecordingAIProvider : BeanPostProcessor {

    /** Conversations sent to the provider, in order */
    val conversations = CopyOnWriteArrayList<AIConversation>()

    override fun postProcessAfterInitialization(bean: Any, beanName: String): Any =
        if (bean is AIProvider) {
            object : AIProvider by bean {
                override fun call(model: String, conversation: AIConversation) =
                    bean.call(model, conversation).also { conversations += conversation }
            }
        } else {
            bean
        }
}
