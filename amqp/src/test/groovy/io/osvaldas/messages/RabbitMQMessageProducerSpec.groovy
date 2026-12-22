package io.osvaldas.messages

import java.time.Duration

import org.springframework.amqp.AmqpException
import org.springframework.amqp.core.Message
import org.springframework.amqp.core.ReturnedMessage
import org.springframework.amqp.rabbit.connection.CorrelationData
import org.springframework.amqp.rabbit.core.RabbitTemplate

import spock.lang.Specification
import spock.lang.Subject

class RabbitMQMessageProducerSpec extends Specification {

    static final String EXCHANGE = 'internal.exchange'

    static final String ROUTING_KEY = 'internal.notification.routing-key'

    static final String PAYLOAD = 'payload'

    RabbitTemplate rabbitTemplate = Mock()

    @Subject
    RabbitMQMessageProducer producer = new RabbitMQMessageProducer(rabbitTemplate, Duration.ofMillis(100))

    void 'should publish the message when the broker confirms and routes it'() {
        when:
            producer.publish(PAYLOAD, EXCHANGE, ROUTING_KEY)
        then:
            1 * rabbitTemplate.convertAndSend(EXCHANGE, ROUTING_KEY, PAYLOAD, _ as CorrelationData) >> {
                String exchange, String routingKey, Object payload, CorrelationData correlation ->
                    correlation.future.complete(new CorrelationData.Confirm(true, null))
            }
        and:
            noExceptionThrown()
    }

    void 'should fail when #reason'() {
        when:
            producer.publish(PAYLOAD, EXCHANGE, ROUTING_KEY)
        then:
            1 * rabbitTemplate.convertAndSend(EXCHANGE, ROUTING_KEY, PAYLOAD, _ as CorrelationData) >> {
                String exchange, String routingKey, Object payload, CorrelationData correlation -> answer(correlation)
            }
        and:
            AmqpException e = thrown()
            e.message.contains(message)
        where:
            reason                         | answer             || message
            'the broker rejects it'        | this.&reject       || 'no exchange'
            'it is returned as unroutable' | this.&returnBack   || 'could not be routed'
            'the broker does not confirm'  | this.&stayQuiet    || 'No broker confirmation'
            'the channel closes'           | this.&closeChannel || 'No broker confirmation'
    }

    void 'should stay interrupted when interrupted while waiting for the broker'() {
        given:
            Thread.currentThread().interrupt()
        when:
            producer.publish(PAYLOAD, EXCHANGE, ROUTING_KEY)
        then:
            AmqpException e = thrown()
            e.cause instanceof InterruptedException
        and:
            Thread.interrupted()
    }

    private static void reject(CorrelationData correlation) {
        correlation.future.complete(new CorrelationData.Confirm(false, 'no exchange'))
    }

    private static void returnBack(CorrelationData correlation) {
        correlation.returned = new ReturnedMessage(
            new Message(new byte[0]), 312, 'NO_ROUTE', EXCHANGE, ROUTING_KEY)
        correlation.future.complete(new CorrelationData.Confirm(true, null))
    }

    private static void stayQuiet(CorrelationData correlation) {
        assert !correlation.future.done
    }

    private static void closeChannel(CorrelationData correlation) {
        correlation.future.completeExceptionally(new IllegalStateException('channel closed'))
    }

}
