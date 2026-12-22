package io.osvaldas.backoffice.domain.notifications

import java.time.Clock
import java.time.Duration

import org.springframework.context.ApplicationEventPublisher

import io.osvaldas.api.email.EmailMessage
import io.osvaldas.backoffice.AbstractSpec
import io.osvaldas.backoffice.repositories.NotificationOutboxRepository
import io.osvaldas.backoffice.repositories.entities.NotificationOutbox
import io.osvaldas.messages.RabbitMQMessageProducer
import io.osvaldas.messages.RabbitProperties
import io.osvaldas.messages.RabbitProperties.Exchanges
import io.osvaldas.messages.RabbitProperties.RoutingKeys
import spock.lang.Subject

class NotificationOutboxServiceSpec extends AbstractSpec {

    static final String TOKEN = 'activation-token'

    static final String EXCHANGE = 'internal.exchange'

    static final String ROUTING_KEY = 'internal.notification.routing-key'

    NotificationOutboxRepository repository = Mock()

    RabbitMQMessageProducer messageProducer = Mock()

    RabbitProperties rabbitProperties = Stub {
        exchanges >> Stub(Exchanges) {
            internal >> EXCHANGE
        }
        routingKeys >> Stub(RoutingKeys) {
            internalNotification >> ROUTING_KEY
        }
    }

    Clock clock = Clock.fixed(DATE.toInstant(), DATE.zone)

    ApplicationEventPublisher eventPublisher = Mock()

    @Subject
    NotificationOutboxService service =
        new NotificationOutboxService(repository, messageProducer, rabbitProperties, clock, eventPublisher)

    void 'should publish #published in order and stop at the first failure when the broker fails on #failing'() {
        given:
            List<NotificationOutbox> rows = ['first', 'second', 'third'].collect {
                new NotificationOutbox(it, NAME, CLIENT_EMAIL, TOKEN)
            }
            List<EmailMessage> attempts = []
        when:
            int count = service.relayPending()
        then:
            1 * repository.lockPending(NotificationOutboxService.BATCH_SIZE) >> rows
            messageProducer.publish(_ as EmailMessage, EXCHANGE, ROUTING_KEY) >> { args ->
                EmailMessage message = args[0]
                attempts << message
                if (message.clientId() == failing) {
                    throw new IllegalStateException('rabbit is down')
                }
            }
        and:
            attempts*.clientId() == published + (failing ? [failing] : [])
            attempts.first() == new EmailMessage('first', NAME, CLIENT_EMAIL, TOKEN)
        and:
            count == published.size()
            rows.findAll { it.publishedAt == DATE }*.clientId == published
            rows.count { it.publishedAt == null } == rows.size() - published.size()
        where:
            failing  || published
            null     || ['first', 'second', 'third']
            'first'  || []
            'second' || ['first']
    }

    void 'should purge messages published before the retention period'() {
        when:
            int purged = service.purgePublished(Duration.ofDays(7))
        then:
            1 * repository.deletePublishedBefore(DATE.minusDays(7)) >> 3
        and:
            purged == 3
    }

}
