package io.osvaldas.notifications

import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.GenericContainer
import org.testcontainers.rabbitmq.RabbitMQContainer

import io.osvaldas.notifications.domain.emails.AbstractEmailSpec

/**
 * Containers are started once per JVM (singleton container pattern) and are shared by all
 * integration specs and the cached Spring context. They are cleaned up by Testcontainers (Ryuk)
 * when the JVM exits, so they must not be stopped after an individual spec.
 */
@SpringBootTest
abstract class AbstractIntegrationSpec extends AbstractEmailSpec {

    static final int MAILPIT_SMTP_PORT = 1025

    static final int MAILPIT_API_PORT = 8025

    static String exchangeName = 'internal.exchange'

    static String queueName = 'notification.queue'

    static String routingKeys = 'internal.notification.routing-key'

    static String deadLetterQueueName = 'notification.dlq'

    @ServiceConnection
    static RabbitMQContainer rabbitMQContainer = new RabbitMQContainer('rabbitmq:4.4.2-management-alpine')

    static GenericContainer mailpitContainer = new GenericContainer<>('axllent/mailpit:v1.35.1')
        .withExposedPorts(MAILPIT_SMTP_PORT, MAILPIT_API_PORT)

    static {
        mailpitContainer.start()
        rabbitMQContainer.start()

        rabbitMQContainer.with {
            execInContainer('rabbitmqadmin', 'declare', 'queue', '--name', queueName)
            execInContainer('rabbitmqadmin', 'declare', 'exchange', '--name', exchangeName, '--type', 'direct')
            execInContainer('rabbitmqadmin', 'declare', 'binding',
                '--source', exchangeName,
                '--destination', queueName,
                '--destination-type', 'queue',
                '--routing-key', routingKeys)
            // Mirrors the dead-letter queue and notification-dlx policy from loans-infra
            execInContainer('rabbitmqadmin', 'declare', 'queue', '--name', deadLetterQueueName)
            execInContainer('rabbitmqctl', 'set_policy', 'notification-dlx', '^notification\\.queue$',
                '{"dead-letter-exchange":"","dead-letter-routing-key":"' + deadLetterQueueName + '"}',
                '--apply-to', 'queues')
        }
    }

    @DynamicPropertySource
    static void mailProperties(DynamicPropertyRegistry registry) {
        registry.add('spring.mail.host', mailpitContainer::getHost)
        registry.add('spring.mail.port') { mailpitContainer.getMappedPort(MAILPIT_SMTP_PORT) }
    }

    static String mailpitApiUrl(String path) {
        "http://${mailpitContainer.host}:${mailpitContainer.getMappedPort(MAILPIT_API_PORT)}${path}"
    }

}
