package io.osvaldas.backoffice.domain.notifications

import static io.osvaldas.backoffice.infra.rest.AbstractControllerSpec.TestRabbitTopologyConfig.EXCHANGE
import static io.osvaldas.backoffice.infra.rest.AbstractControllerSpec.TestRabbitTopologyConfig.QUEUE
import static io.osvaldas.backoffice.infra.rest.AbstractControllerSpec.TestRabbitTopologyConfig.ROUTING_KEY

import org.springframework.amqp.core.Binding
import org.springframework.amqp.rabbit.core.RabbitAdmin
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.beans.factory.annotation.Autowired

import io.osvaldas.backoffice.infra.rest.AbstractControllerSpec
import io.osvaldas.backoffice.repositories.entities.NotificationOutbox

class NotificationOutboxRelayIntegrationSpec extends AbstractControllerSpec {

    static final String TOKEN = 'activation-token'

    @Autowired
    NotificationOutboxService outboxService

    @Autowired
    RabbitAdmin rabbitAdmin

    @Autowired
    RabbitTemplate rabbitTemplate

    void setup() {
        rabbitAdmin.purgeQueue(QUEUE)
    }

    void cleanup() {
        rabbitAdmin.initialize()
    }

    void 'should mark the message as published and deliver it to the queue when the broker routes it'() {
        given:
            NotificationOutbox row = savePendingMessage()
        when:
            int published = outboxService.relayPending()
        then:
            published == 1
            notificationOutboxRepository.findById(row.id).get().publishedAt != null
        and:
            objectMapper.readValue(rabbitTemplate.receive(QUEUE, 5000L).body, Map) ==
                [clientId: CLIENT_ID, fullName: NAME, email: CLIENT_EMAIL, activationToken: TOKEN]
    }

    void 'should keep the message pending until the broker is repaired when #problem'() {
        given:
            NotificationOutbox row = savePendingMessage()
            breakTopology(rabbitAdmin)
        when:
            int published = outboxService.relayPending()
        then:
            published == 0
            notificationOutboxRepository.findById(row.id).get().publishedAt == null
        when:
            rabbitAdmin.initialize()
        then:
            outboxService.relayPending() == 1
            notificationOutboxRepository.findById(row.id).get().publishedAt != null
        where:
            problem                                | breakTopology
            'the exchange is not bound to a queue' | { RabbitAdmin admin ->
                admin.removeBinding(new Binding(QUEUE, Binding.DestinationType.QUEUE, EXCHANGE, ROUTING_KEY, [:]))
            }
            'the exchange does not exist'          | { RabbitAdmin admin -> admin.deleteExchange(EXCHANGE) }
    }

    private NotificationOutbox savePendingMessage() {
        notificationOutboxRepository.save(new NotificationOutbox(CLIENT_ID, NAME, CLIENT_EMAIL, TOKEN))
    }

}
