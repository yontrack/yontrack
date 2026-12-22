package net.nemerosa.ontrack.extension.github.ingestion.queue

import net.nemerosa.ontrack.extension.github.ingestion.AbstractIngestionTestSupport
import net.nemerosa.ontrack.it.waitUntil
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.springframework.amqp.core.AmqpAdmin
import org.springframework.amqp.core.AmqpTemplate
import org.springframework.amqp.core.Declarables
import org.springframework.amqp.core.Queue
import org.springframework.amqp.rabbit.connection.ConnectionFactory
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/**
 * The GitHub ingestion queues are delivered to one consumer at a time, whatever the number of
 * consumers - one per backend - and fail over to another consumer when the active one goes away.
 *
 * The behaviour is checked on a queue of the test's own, built like the ingestion queues: the
 * broker of the integration tests is shared by the test JVMs of the modules running at the same
 * time, and every one of them loading the GitHub extension consumes the real ingestion queues
 * (#2270). On those, the active consumer may be another JVM's, which then gets the messages.
 */
@OptIn(ExperimentalTime::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AsyncIngestionHookQueueSingleActiveConsumerIT : AbstractIngestionTestSupport() {

    @Autowired
    private lateinit var connectionFactory: ConnectionFactory

    @Autowired
    private lateinit var amqpTemplate: AmqpTemplate

    @Autowired
    private lateinit var amqpAdmin: AmqpAdmin

    @Autowired
    @Qualifier("gitHubIngestionTopicBindings")
    private lateinit var gitHubIngestionTopicBindings: Declarables

    private fun consumer(queue: String, received: MutableList<String>) =
        SimpleMessageListenerContainer(connectionFactory).apply {
            setQueueNames(queue)
            setMessageListener { message -> received += message.body.toString(Charsets.UTF_8) }
        }

    private fun publish(queue: String, message: String) {
        // Default exchange: the routing key is the name of the queue
        amqpTemplate.convertAndSend("", queue, message)
    }

    @Test
    fun `The ingestion queues are declared with a single active consumer`() {
        val queues = gitHubIngestionTopicBindings.getDeclarablesByType(Queue::class.java)
        val default = queues.find { it.name == "github.ingestion.v2.default" }
        assertNotNull(default, "Default ingestion queue is declared")
        queues.forEach { queue ->
            assertEquals(true, queue.arguments["x-single-active-consumer"], "${queue.name} has a single active consumer")
            assertTrue(queue.isDurable, "${queue.name} is durable")
        }
    }

    @Test
    fun `Only one consumer receives the messages, in order, and another one takes over when it stops`() {
        val queue = AsyncIngestionHookQueueConfig.queue(uid("github.ingestion.test."))
        amqpAdmin.declareQueue(queue)
        val receivedByFirst = CopyOnWriteArrayList<String>()
        val receivedBySecond = CopyOnWriteArrayList<String>()
        val first = consumer(queue.name, receivedByFirst)
        val second = consumer(queue.name, receivedBySecond)
        try {
            // The first consumer to register is the active one. `start` returns once the
            // consumers of the container are registered on the broker.
            first.start()
            second.start()

            val firstMessages = (1..10).map { uid("first-") }
            firstMessages.forEach { publish(queue.name, it) }
            waitUntil("First messages received", interval = 200.milliseconds, timeout = 30.seconds) {
                receivedByFirst.size >= firstMessages.size
            }
            assertEquals(firstMessages, receivedByFirst, "Received in order")
            assertTrue(receivedBySecond.isEmpty(), "The second consumer received nothing")

            // The active consumer goes away
            first.stop()

            val secondMessages = (1..10).map { uid("second-") }
            secondMessages.forEach { publish(queue.name, it) }
            waitUntil("Second messages received by the second consumer", interval = 200.milliseconds, timeout = 30.seconds) {
                receivedBySecond.size >= secondMessages.size
            }
            assertEquals(secondMessages, receivedBySecond, "Received in order")
            assertEquals(firstMessages, receivedByFirst, "The stopped consumer received nothing more")
        } finally {
            first.stop()
            second.stop()
            amqpAdmin.deleteQueue(queue.name)
        }
    }

}
