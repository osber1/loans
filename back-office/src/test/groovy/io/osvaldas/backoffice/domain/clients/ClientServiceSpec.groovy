package io.osvaldas.backoffice.domain.clients

import static io.osvaldas.api.clients.Status.ACTIVE
import static io.osvaldas.api.clients.Status.DELETED
import static io.osvaldas.api.clients.Status.REGISTERED
import static io.osvaldas.api.util.ExceptionMessages.ACTIVATION_LINK_INVALID
import static java.util.Optional.empty
import static java.util.Optional.of
import static org.springframework.http.HttpStatus.BAD_REQUEST

import java.time.Clock
import java.time.Duration
import java.time.ZonedDateTime

import org.springframework.context.ApplicationEventPublisher

import io.osvaldas.api.email.EmailMessage
import io.osvaldas.api.exceptions.ApiRequestException
import io.osvaldas.api.exceptions.BadRequestException
import io.osvaldas.backoffice.AbstractSpec
import io.osvaldas.backoffice.domain.notifications.NotificationOutboxService
import io.osvaldas.backoffice.infra.configuration.PropertiesConfig
import io.osvaldas.backoffice.repositories.ClientRepository
import io.osvaldas.backoffice.repositories.entities.Client
import spock.lang.Subject

class ClientServiceSpec extends AbstractSpec {

    static final String TOKEN = 'activation-token'

    static final ZonedDateTime TOMORROW = DATE.plusDays(1)

    static final ZonedDateTime A_SECOND_AGO = DATE.minusSeconds(1)

    ClientRepository clientRepository = Mock()

    NotificationOutboxService notificationOutbox = Mock()

    Clock clock = Clock.fixed(DATE.toInstant(), DATE.zone)

    PropertiesConfig config = Stub {
        activationTokenTtl >> Duration.ofDays(7)
    }

    @Subject
    ClientService clientService = new ClientService(clientRepository, notificationOutbox, clock, config,
        Stub(ApplicationEventPublisher))

    void 'should email the activation token and store only its hash and expiry when registering a client'() {
        given:
            Client client = buildClient('', [] as Set, REGISTERED)
            EmailMessage sent
        when:
            Client registeredClient = clientService.registerClient(client)
        then:
            1 * clientRepository.existsByPersonalCode(CLIENT_PERSONAL_CODE) >> false
            1 * clientRepository.saveAndFlush(client) >> client
            1 * notificationOutbox.enqueue(_ as EmailMessage) >> { EmailMessage message -> sent = message }
        and:
            registeredClient.id
            sent == new EmailMessage(registeredClient.id, 'Name Surname', CLIENT_EMAIL, sent.activationToken())
        and:
            client.activationTokenHash == ActivationTokens.hash(sent.activationToken())
            client.activationTokenExpiresAt == DATE.plusDays(7)
    }

    void 'should activate registered client when the token matches'() {
        given:
            Client client = clientWithActivationToken(TOKEN, TOMORROW)
        when:
            clientService.activateClient(CLIENT_ID, TOKEN)
        then:
            1 * clientRepository.findById(CLIENT_ID) >> of(client)
        and:
            client.status == ACTIVE
            client.activationTokenHash == null
            client.activationTokenExpiresAt == null
    }

    void 'should not activate client when #reason'() {
        given:
            Client client = clientWithActivationToken(stored, expiresAt).tap {
                status = clientStatus
            }
        when:
            clientService.activateClient(CLIENT_ID, token)
        then:
            1 * clientRepository.findById(CLIENT_ID) >> of(client)
        and:
            ApiRequestException e = thrown()
            e.class == exceptionType
            e.httpStatus == BAD_REQUEST
            e.message == ACTIVATION_LINK_INVALID
            client.status == clientStatus
        where:
            reason                  | token   | stored | expiresAt    | clientStatus || exceptionType
            'token is wrong'        | 'other' | TOKEN  | TOMORROW     | REGISTERED   || BadRequestException
            'token is empty'        | ''      | TOKEN  | TOMORROW     | REGISTERED   || BadRequestException
            'a wrong token expired' | 'other' | TOKEN  | A_SECOND_AGO | REGISTERED   || BadRequestException
            'no token is stored'    | TOKEN   | null   | null         | REGISTERED   || BadRequestException
            'client is deleted'     | TOKEN   | TOKEN  | TOMORROW     | DELETED      || BadRequestException
            'client is active'      | TOKEN   | TOKEN  | TOMORROW     | ACTIVE       || BadRequestException
            'token has expired'     | TOKEN   | TOKEN  | A_SECOND_AGO | REGISTERED   || ActivationLinkExpiredException
            'token expires now'     | TOKEN   | TOKEN  | DATE         | REGISTERED   || ActivationLinkExpiredException
    }

    private Client clientWithActivationToken(String token, ZonedDateTime expiresAt) {
        buildClient(CLIENT_ID, [] as Set, REGISTERED).tap {
            activationTokenHash = token?.with { ActivationTokens.hash(it) }
            activationTokenExpiresAt = expiresAt
        }
    }

}
