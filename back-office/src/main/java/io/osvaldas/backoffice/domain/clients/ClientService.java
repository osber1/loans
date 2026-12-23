package io.osvaldas.backoffice.domain.clients;

import static io.osvaldas.api.clients.Status.ACTIVE;
import static io.osvaldas.api.clients.Status.DELETED;
import static io.osvaldas.api.clients.Status.REGISTERED;
import static io.osvaldas.api.util.ExceptionMessages.ACTIVATION_LINK_INVALID;
import static io.osvaldas.api.util.ExceptionMessages.CLIENT_ALREADY_EXIST;
import static io.osvaldas.api.util.ExceptionMessages.CLIENT_NOT_ACTIVE;
import static io.osvaldas.api.util.ExceptionMessages.CLIENT_NOT_FOUND;
import static io.osvaldas.backoffice.repositories.specifications.ClientSpecifications.clientStatusIs;
import static org.springframework.transaction.annotation.Propagation.MANDATORY;

import java.time.Clock;
import java.time.ZonedDateTime;
import java.util.Objects;
import java.util.Optional;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.osvaldas.api.clients.Status;
import io.osvaldas.api.email.EmailMessage;
import io.osvaldas.api.exceptions.BadRequestException;
import io.osvaldas.api.exceptions.ClientNotActiveException;
import io.osvaldas.api.exceptions.NotFoundException;
import io.osvaldas.backoffice.domain.logins.LoginService;
import io.osvaldas.backoffice.domain.notifications.NotificationOutboxService;
import io.osvaldas.backoffice.infra.configuration.PropertiesConfig;
import io.osvaldas.backoffice.repositories.ClientRepository;
import io.osvaldas.backoffice.repositories.entities.Client;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class ClientService {

    private final ClientRepository clientRepository;

    private final NotificationOutboxService notificationOutbox;

    private final LoginService loginService;

    private final Clock clock;

    private final PropertiesConfig config;

    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public Client registerClient(Client client) {
        if (clientRepository.existsByPersonalCode(client.getPersonalCode())) {
            throw new BadRequestException(CLIENT_ALREADY_EXIST);
        }
        client.setRandomId();
        String activationToken = ActivationTokens.newToken();
        client.setActivationTokenHash(ActivationTokens.hash(activationToken));
        client.setActivationTokenExpiresAt(ZonedDateTime.now(clock).plus(config.getActivationTokenTtl()));
        Client savedClient = clientRepository.saveAndFlush(client);
        log.info("Client registered: {}", savedClient.getId());
        notificationOutbox.enqueue(new EmailMessage(savedClient.getId(), savedClient.getFullName(), savedClient.getEmail(), activationToken));
        eventPublisher.publishEvent(new ClientRegisteredEvent());
        return savedClient;
    }

    @Transactional(readOnly = true)
    public Page<Client> getClients(int page, int size) {
        return clientRepository.findAll(pageRequest(page, size));
    }

    @Transactional(readOnly = true)
    public Page<Client> getClientsByStatus(Status status, int page, int size) {
        return clientRepository.findAll(clientStatusIs(status), pageRequest(page, size));
    }

    @Transactional(readOnly = true)
    public Client getClient(String id) {
        return findClient(id);
    }

    @Transactional(readOnly = true)
    public void requireActiveClient(String id) {
        Optional.ofNullable(id)
            .flatMap(clientRepository::findById)
            .filter(client -> ACTIVE == client.getStatus())
            .orElseThrow(InactiveClientAccessException::new);
    }

    @Transactional(propagation = MANDATORY)
    public Client getClientForUpdate(String id) {
        return findClientForUpdate(id);
    }

    @Transactional
    public Client updateClient(Client changes) {
        String id = changes.getId();
        log.info("Updating client: {}", id);
        Client client = findClient(id);
        if (!Objects.equals(client.getVersion(), changes.getVersion())) {
            throw new ObjectOptimisticLockingFailureException(Client.class, id);
        }
        boolean loginChanged = !hasSameLogin(client, changes);
        applyChanges(client, changes);
        Client savedClient = clientRepository.saveAndFlush(client);
        if (loginChanged) {
            loginService.update(savedClient);
        }
        return savedClient;
    }

    @Transactional
    public void deleteClient(String id) {
        log.info("Deleting client: {}", id);
        Client client = findClient(id);
        client.setStatus(DELETED);
        clientRepository.saveAndFlush(client);
        loginService.disable(id);
    }

    @Transactional
    public void sendLoginEmail(String id) {
        Client client = findClientForUpdate(id);
        if (ACTIVE != client.getStatus()) {
            throw new ClientNotActiveException(CLIENT_NOT_ACTIVE);
        }
        loginService.create(client);
    }

    @Transactional(readOnly = true)
    public void checkActivationLink(String id, String token) {
        requireValidActivationLink(findClient(id), token);
    }

    @Transactional
    public void activateClient(String id, String token) {
        Client client = findClient(id);
        requireValidActivationLink(client, token);
        log.info("Activating client: {}", id);
        client.setStatus(ACTIVE);
        client.setActivationTokenHash(null);
        client.setActivationTokenExpiresAt(null);
        clientRepository.saveAndFlush(client);
        loginService.create(client);
        eventPublisher.publishEvent(new ClientActivatedEvent());
    }

    private void requireValidActivationLink(Client client, String token) {
        ZonedDateTime expiresAt = client.getActivationTokenExpiresAt();
        if (REGISTERED != client.getStatus()
            || expiresAt == null
            || !ActivationTokens.matches(token, client.getActivationTokenHash())) {
            throw new BadRequestException(ACTIVATION_LINK_INVALID);
        }
        if (!expiresAt.isAfter(ZonedDateTime.now(clock))) {
            throw new ActivationLinkExpiredException();
        }
    }

    private static void applyChanges(Client client, Client changes) {
        client.setFirstName(changes.getFirstName());
        client.setLastName(changes.getLastName());
        client.setEmail(changes.getEmail());
        client.setPhoneNumber(changes.getPhoneNumber());
    }

    private static boolean hasSameLogin(Client client, Client changes) {
        return client.getEmail().equals(changes.getEmail())
            && client.getFirstName().equals(changes.getFirstName())
            && client.getLastName().equals(changes.getLastName());
    }

    private static Pageable pageRequest(int page, int size) {
        return PageRequest.of(page, size, Sort.by("lastName").descending().and(Sort.by("id")));
    }

    private Client findClient(String id) {
        return clientRepository.findById(id)
            .orElseThrow(() -> new NotFoundException(CLIENT_NOT_FOUND.formatted(id)));
    }

    private Client findClientForUpdate(String id) {
        return clientRepository.findForUpdateById(id)
            .orElseThrow(() -> new NotFoundException(CLIENT_NOT_FOUND.formatted(id)));
    }

}
