package io.osvaldas.notifications.domain.emails.rabbit.mq;

import static io.osvaldas.notifications.domain.emails.EmailBuilder.buildActivationEmail;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.osvaldas.api.email.EmailMessage;
import io.osvaldas.notifications.domain.emails.EmailService;
import io.osvaldas.notifications.infra.configuration.PropertiesConfig;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
public class NotificationConsumer {

    private final EmailService emailService;

    private final PropertiesConfig config;

    private final Counter sentEmails;

    private final Counter failedEmails;

    // Both outcomes are registered up front, because Prometheus increase() misses the first event of a new series
    public NotificationConsumer(EmailService emailService, PropertiesConfig config, MeterRegistry registry) {
        this.emailService = emailService;
        this.config = config;
        sentEmails = registry.counter("notification.emails", "outcome", "sent");
        failedEmails = registry.counter("notification.emails", "outcome", "failed");
    }

    @RabbitListener(queues = "${rabbitmq.queues.notification}")
    public void consume(EmailMessage message) {
        log.info("Received activation email request for client: {}", message.clientId());
        try {
            String activationLink = config.getActivationLink().formatted(message.clientId(), message.activationToken());
            emailService.send(message.email(), buildActivationEmail(message.fullName(), activationLink));
        } catch (RuntimeException e) {
            failedEmails.increment();
            throw e;
        }
        sentEmails.increment();
        log.info("Activation email sent for client: {}", message.clientId());
    }
}
